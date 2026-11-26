package com.nectar.bots;

import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.UserRepository;
import com.nectar.repositories.WalletRepository;
import com.nectar.security.PasswordService;
import com.nectar.trading.MatchingEngine;
import com.nectar.trading.Order;
import com.nectar.trading.OrderBook;
import com.nectar.trading.Trade;
import com.nectar.trading.TradingService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;

public final class BotManager {

    private static final Logger LOGGER = Logger.getLogger(BotManager.class.getName());
    // Controlled-random trading limits. These are deliberately conservative.
    private static final BigDecimal BOT_MAX_EXECUTION_QUANTITY = new BigDecimal("0.01000000");
    private static final BigDecimal RECOVERY_REFERENCE_PRICE = new BigDecimal("6440.43000000");
    private static final BigDecimal MAX_REFERENCE_DEVIATION = new BigDecimal("0.00500000"); // +/- 0.5%
    // Recent market prices must be near the current anchor and supported by
    // multiple executions before they can influence it.
    private static final BigDecimal MAX_MARKET_REFERENCE_DEVIATION =
            new BigDecimal("0.05000000"); // +/- 5%
    private static final BigDecimal MAX_REFERENCE_STEP_PER_CYCLE =
            new BigDecimal("0.00250000"); // at most +/- 0.25% per 10-second cycle
    private static final int REFERENCE_PRICE_SAMPLE_SIZE = 21;
    private static final int MIN_VALID_MARKET_TRADES = 3;
    private static final int MAX_BOT_EXECUTIONS_PER_CYCLE = 3;
    private static final long BOT_EXECUTION_COOLDOWN_MS = 8_000L;
    private static final double RANDOM_BOT_TRADE_PROBABILITY = 0.75;
    // private static final BigDecimal STRATEGY_SIGNAL_THRESHOLD = new BigDecimal("0.00050000");
    private static final int STRATEGY_TREND_SAMPLE_SIZE = 8;
    private final Map<Long, Long> lastBotExecutionAt = new ConcurrentHashMap<>();
    // Keep a shallow, two-sided ladder. New quotes are added as levels are consumed;
    // existing orders are not mass-cancelled, avoiding reservation-release races.
    private static final int LIQUIDITY_MAX_QUOTES_PER_SIDE = 4;
    // Meaningful maker depth. Each side is still constrained by the bot's
    // real available wallet balance and existing reservations.
    private static final BigDecimal TARGET_LIQUIDITY_QUOTE_QTY = new BigDecimal("0.50000000");
    private static final BigDecimal MIN_RETAINED_QUOTE_QTY = new BigDecimal("0.25000000");
    // Reprice resting quotes after a moderate 0.075% move from fair value.
    // Refresh quotes after a 0.005% fair-value change so the liquidity ladder
    // follows genuine market movement and the existing randomized spread.
    private static final BigDecimal MAX_QUOTE_TARGET_DEVIATION = new BigDecimal("0.00005000");
    // Each backend start recovers from the agreed baseline; genuine recent
    // executions then move it gradually, at most once per bot cycle.
    private volatile BigDecimal stableReferencePrice = RECOVERY_REFERENCE_PRICE;

    private final DatabaseManager databaseManager;
    private final TradingService tradingService;
    private final BotRepository botRepository;
    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final PasswordService passwordService;

    private ScheduledExecutorService scheduler;
    private volatile boolean running = false;

    public BotManager(DatabaseManager databaseManager, TradingService tradingService) {
        this.databaseManager = databaseManager;
        this.tradingService = tradingService;
        this.botRepository = new BotRepository();
        this.userRepository = new UserRepository();
        this.walletRepository = new WalletRepository();
        this.passwordService = new PasswordService();

        initializeBotAccounts();
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "NECTAR-BotScheduler");
            t.setDaemon(true);
            return t;
        });

        // Run bot cycle every 10 seconds (with initial delay of 3 seconds)
        scheduler.scheduleWithFixedDelay(this::runBotCycle, 3, 10, TimeUnit.SECONDS);
        LOGGER.info("NECTAR automated bot engine started (cycle: 10s).");
    }

    public synchronized void stop() {
        running = false;
        if (scheduler != null && !scheduler.isShutdown()) {
            scheduler.shutdown();
            LOGGER.info("NECTAR automated bot engine stopped.");
        }
    }

    public boolean isRunning() {
        return running;
    }

    public BotRepository getBotRepository() {
        return botRepository;
    }

    public void initializeBotAccounts() {
        try (Connection conn = databaseManager.getConnection()) {
            conn.setAutoCommit(false);
            try {
                setupBot(conn, "bot_momentum", "MOMENTUM", new BigDecimal("50000"), new BigDecimal("100000"));
                setupBot(conn, "bot_contrarian", "CONTRARIAN", new BigDecimal("50000"), new BigDecimal("100000"));
                setupBot(conn, "bot_liquidity", "LIQUIDITY", new BigDecimal("50000"), new BigDecimal("100000"));
                setupBot(conn, "bot_opportunistic", "OPPORTUNISTIC", new BigDecimal("50000"), new BigDecimal("100000"));
                conn.commit();
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            LOGGER.warning("Could not initialize bot accounts: " + e.getMessage());
        }
    }

    private void setupBot(
            Connection conn,
            String username,
            String strategy,
            BigDecimal maxOrderValue,
            BigDecimal maxExposure
    ) throws SQLException {
        Optional<UserRepository.User> userOpt = userRepository.findByUsernameOrEmail(conn, username);
        long botUserId;
        if (userOpt.isEmpty()) {
            char[] generatedPassword =
                    (UUID.randomUUID().toString() + UUID.randomUUID()).toCharArray();
            String passwordHash;
            try {
                passwordHash = passwordService.hashPassword(generatedPassword);
            } finally {
                Arrays.fill(generatedPassword, '\0');
            }
            botUserId = userRepository.createUser(conn, username, username + "@nectar.internal", passwordHash);
            walletRepository.createInitialWallet(conn, botUserId);

            boolean updated = walletRepository.updateBalances(
                    conn, botUserId,
                    WalletRepository.INITIAL_INR_GRANT, BigDecimal.ZERO,
                    new BigDecimal("100.00000000"), BigDecimal.ZERO,
                    0
            );
            if (!updated) {
                throw new SQLException("Could not seed bot wallet");
            }
            String transactionGroupId = UUID.randomUUID().toString();
            walletRepository.insertLedgerEntry(
                    conn, transactionGroupId, "SYSTEM", null, "CHIX", "DEBIT",
                    new BigDecimal("100.00000000"), "BOT_SEED", String.valueOf(botUserId)
            );
            walletRepository.insertLedgerEntry(
                    conn, transactionGroupId, "USER", botUserId, "CHIX", "CREDIT",
                    new BigDecimal("100.00000000"), "BOT_SEED", String.valueOf(botUserId)
            );
        } else {
            botUserId = userOpt.get().id();
        }

        botRepository.registerBotAccount(conn, botUserId, strategy, true, maxOrderValue, maxExposure);
    }

    public void runBotCycle() {
        long cycleStarted = System.currentTimeMillis();
        LOGGER.info("========== NECTAR BOT CYCLE START ==========");
        try (Connection conn = databaseManager.getConnection()) {
            refreshStableReferencePrice(conn);
            List<BotRepository.BotAccount> bots = botRepository.findAllBots(conn);
            List<BigDecimal> recentPrices = botRepository.findRecentTradePrices(
                    conn, STRATEGY_TREND_SAMPLE_SIZE);
            LOGGER.info("Bot cycle loaded " + bots.size() + " bot account(s); recent market prices="
                    + recentPrices.size());

            int[] executionsThisCycle = {0};
            for (BotRepository.BotAccount bot : bots) {
                if (!bot.enabled()) {
                    logDecision(bot, "SKIPPED: bot is disabled");
                    continue;
                }

                try {
                    LOGGER.info("[BOT " + bot.strategy() + "] evaluating strategy...");
                    switch (bot.strategy()) {
                        case "MOMENTUM" -> executeMomentumBot(bot, executionsThisCycle, recentPrices);
                        case "CONTRARIAN" -> executeContrarianBot(bot, executionsThisCycle, recentPrices);
                        case "LIQUIDITY" -> executeLiquidityBot(bot);
                        case "OPPORTUNISTIC" -> executeOpportunisticBot(bot, executionsThisCycle);
                        default -> logDecision(bot, "SKIPPED: unknown strategy " + bot.strategy());
                    }
                } catch (Exception e) {
                    LOGGER.warning("[BOT " + bot.strategy() + "] cycle error: "
                            + e.getClass().getSimpleName() + ": " + e.getMessage());
                    recordBotDecision(bot.id(), null, "ERROR: " + e.getMessage());
                }
            }
        } catch (SQLException | RuntimeException e) {
            // Keep ScheduledExecutorService alive: an uncaught exception would suppress
            // every subsequent fixed-delay execution.
            LOGGER.severe("NECTAR bot cycle failed but scheduler will continue: "
                    + e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            LOGGER.info("========== NECTAR BOT CYCLE END (" +
                    (System.currentTimeMillis() - cycleStarted) + " ms) ==========");
        }
    }

    /**
     * The exchange starts from the explicitly agreed recovery anchor. External
     * executions may move it only when at least three recent external prices
     * are within 5% of the current anchor. The median of those credible prices
     * is applied gradually, with a maximum 0.25% move per 10-second cycle.
     *
     * Bot-to-bot trades remain part of the exchange's real execution tape and
     * contribute to the reference price alongside customer executions.
     */
    private void refreshStableReferencePrice(Connection conn) throws SQLException {
        // All executed trades contribute to the market tape, including trades
        // between bots. Keep the median and per-cycle movement limit to avoid
        // allowing one isolated execution to move the reference price sharply.
        List<BigDecimal> marketPrices =
                botRepository.findRecentTradePrices(conn, REFERENCE_PRICE_SAMPLE_SIZE);

        BigDecimal current = stableReferencePrice;
        BigDecimal lowerBound = current.multiply(
                BigDecimal.ONE.subtract(MAX_MARKET_REFERENCE_DEVIATION));
        BigDecimal upperBound = current.multiply(
                BigDecimal.ONE.add(MAX_MARKET_REFERENCE_DEVIATION));

        List<BigDecimal> crediblePrices = marketPrices.stream()
                .filter(price -> price.compareTo(lowerBound) >= 0
                        && price.compareTo(upperBound) <= 0)
                .sorted()
                .toList();

        if (crediblePrices.size() < MIN_VALID_MARKET_TRADES) {
            LOGGER.info("[BOT PRICE ANCHOR] holding recovery/reference price INR " + current
                    + "; credible market trades=" + crediblePrices.size()
                    + "/" + MIN_VALID_MARKET_TRADES
                    + " (sampled " + marketPrices.size() + ")");
            return;
        }

        int middle = crediblePrices.size() / 2;
        BigDecimal target;
        if (crediblePrices.size() % 2 == 1) {
            target = crediblePrices.get(middle);
        } else {
            target = crediblePrices.get(middle - 1).add(crediblePrices.get(middle))
                    .divide(new BigDecimal("2"), 8, RoundingMode.HALF_UP);
        }

        BigDecimal difference = target.subtract(current);
        if (difference.compareTo(BigDecimal.ZERO) == 0) {
            LOGGER.info("[BOT PRICE ANCHOR] unchanged at INR " + current
                    + "; credible market median INR " + target);
            return;
        }

        BigDecimal maxStep = current.multiply(MAX_REFERENCE_STEP_PER_CYCLE);
        BigDecimal appliedStep = difference.abs().min(maxStep);
        BigDecimal next = difference.signum() > 0
                ? current.add(appliedStep)
                : current.subtract(appliedStep);
        next = next.setScale(8, RoundingMode.HALF_UP);

        stableReferencePrice = next;
        LOGGER.info("[BOT PRICE ANCHOR] INR " + current + " -> INR " + next
                + "; credible external median INR " + target
                + "; max movement this cycle="
                + MAX_REFERENCE_STEP_PER_CYCLE.multiply(new BigDecimal("100")) + "%");
    }

    private BigDecimal getStableReferencePrice() {
        return stableReferencePrice;
    }

    private void executeLiquidityBot(BotRepository.BotAccount bot) throws Exception {
        OrderBook book = tradingService.getMatchingEngine().getOrderBook();
        BigDecimal reference = getStableReferencePrice();
        if (reference == null || reference.compareTo(BigDecimal.ZERO) <= 0) {
            logDecision(bot, "SKIPPED: no valid reference price");
            return;
        }

        // Use the stable exchange reference as the primary anchor. Only use an
        // external two-sided midpoint when BOTH quotes are within the permitted
        // reference band. Excluding this bot prevents its own stale quotes from
        // feeding back into the next quote calculation.
        BigDecimal lowerBound = reference.multiply(
                BigDecimal.ONE.subtract(MAX_REFERENCE_DEVIATION));
        BigDecimal upperBound = reference.multiply(
                BigDecimal.ONE.add(MAX_REFERENCE_DEVIATION));
        Order bestBid = book.getBestBidExcludingUser(bot.userId());
        Order bestAsk = book.getBestAskExcludingUser(bot.userId());
        boolean validBid = bestBid != null
                && bestBid.limitPrice().compareTo(lowerBound) >= 0
                && bestBid.limitPrice().compareTo(upperBound) <= 0;
        boolean validAsk = bestAsk != null
                && bestAsk.limitPrice().compareTo(lowerBound) >= 0
                && bestAsk.limitPrice().compareTo(upperBound) <= 0;

        BigDecimal mid = reference;
        if (validBid && validAsk
                && bestBid.limitPrice().compareTo(bestAsk.limitPrice()) < 0) {
            mid = bestBid.limitPrice().add(bestAsk.limitPrice())
                    .divide(new BigDecimal("2"), 8, RoundingMode.HALF_UP);
        }

        List<Order> openOrders = tradingService.getUserOpenOrders(bot.userId());
        List<Order> buyQuotes = openOrders.stream()
                .filter(o -> o.side() == Order.Side.BUY && o.type() == Order.OrderType.LIMIT
                        && o.remainingQuantity().compareTo(BigDecimal.ZERO) > 0)
                .toList();
        List<Order> sellQuotes = openOrders.stream()
                .filter(o -> o.side() == Order.Side.SELL && o.type() == Order.OrderType.LIMIT
                        && o.remainingQuantity().compareTo(BigDecimal.ZERO) > 0)
                .toList();

        // Never leave this account with a crossed maker ladder. Self-trade
        // prevention correctly blocks matching an account against itself, but
        // crossed quotes still distort the public book and reserve balances.
        // If any own bid is at or above any own ask, clear this bot's resting
        // liquidity quotes and rebuild them around the safe target prices below.
        BigDecimal highestOwnBid = buyQuotes.stream()
                .map(Order::limitPrice)
                .max(BigDecimal::compareTo)
                .orElse(null);
        BigDecimal lowestOwnAsk = sellQuotes.stream()
                .map(Order::limitPrice)
                .min(BigDecimal::compareTo)
                .orElse(null);
        if (highestOwnBid != null && lowestOwnAsk != null
                && highestOwnBid.compareTo(lowestOwnAsk) >= 0) {
            LOGGER.warning("[BOT LIQUIDITY] crossed own quote ladder detected: best bid INR "
                    + highestOwnBid + " >= best ask INR " + lowestOwnAsk
                    + "; cancelling own resting quotes and rebuilding safely");
            for (Order quote : buyQuotes) {
                tradingService.cancelOrder(bot.userId(), quote.id());
            }
            for (Order quote : sellQuotes) {
                tradingService.cancelOrder(bot.userId(), quote.id());
            }
            buyQuotes = List.of();
            sellQuotes = List.of();
        }

        // Keep new quotes close to fair value and never cross a valid external
        // opposing quote. Final prices are also constrained to the reference band.
        double halfSpread = ThreadLocalRandom.current().nextDouble(0.00010, 0.00040);
        BigDecimal bidPrice = mid.multiply(
                BigDecimal.ONE.subtract(BigDecimal.valueOf(halfSpread)))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal askPrice = mid.multiply(
                BigDecimal.ONE.add(BigDecimal.valueOf(halfSpread)))
                .setScale(2, RoundingMode.HALF_UP);

        if (validAsk && bidPrice.compareTo(bestAsk.limitPrice()) >= 0) {
            bidPrice = bestAsk.limitPrice().subtract(new BigDecimal("0.01"));
        }
        if (validBid && askPrice.compareTo(bestBid.limitPrice()) <= 0) {
            askPrice = bestBid.limitPrice().add(new BigDecimal("0.01"));
        }

        bidPrice = bidPrice.max(lowerBound.setScale(2, RoundingMode.CEILING));
        askPrice = askPrice.min(upperBound.setScale(2, RoundingMode.FLOOR));

        if (bidPrice.compareTo(BigDecimal.ZERO) <= 0 || askPrice.compareTo(bidPrice) <= 0) {
            logDecision(bot, "HOLD: safe reference-price spread is unavailable");
            return;
        }

        placeLiquidityLevelIfNeeded(bot, Order.Side.BUY, bidPrice, buyQuotes);
        placeLiquidityLevelIfNeeded(bot, Order.Side.SELL, askPrice, sellQuotes);
    }

    private void placeLiquidityLevelIfNeeded(
            BotRepository.BotAccount bot,
            Order.Side side,
            BigDecimal targetPrice,
            List<Order> existingQuotes
    ) throws Exception {
        BigDecimal reference = getStableReferencePrice();
        BigDecimal lowerBound = reference.multiply(
                BigDecimal.ONE.subtract(MAX_REFERENCE_DEVIATION));
        BigDecimal upperBound = reference.multiply(
                BigDecimal.ONE.add(MAX_REFERENCE_DEVIATION));

        // Remove dust, out-of-band, and materially mispriced quotes. This lets
        // maker liquidity follow genuine execution-price changes instead of
        // leaving old quotes in place indefinitely.
        for (Order quote : existingQuotes) {
            boolean undersized = quote.remainingQuantity()
                    .compareTo(MIN_RETAINED_QUOTE_QTY) < 0;
            boolean outsideReferenceBand = quote.limitPrice().compareTo(lowerBound) < 0
                    || quote.limitPrice().compareTo(upperBound) > 0;
            BigDecimal targetDrift = quote.limitPrice().subtract(targetPrice).abs()
                    .divide(targetPrice, 8, RoundingMode.HALF_UP);
            boolean materiallyMispriced = targetDrift.compareTo(
                    MAX_QUOTE_TARGET_DEVIATION) > 0;

            if (undersized || outsideReferenceBand || materiallyMispriced) {
                tradingService.cancelOrder(bot.userId(), quote.id());
                String reason = undersized
                        ? "undersized"
                        : outsideReferenceBand
                                ? "outside reference-price band"
                                : "target price moved; drift=" + targetDrift;
                LOGGER.info("[BOT LIQUIDITY] cancelled " + side
                        + " quote #" + quote.id()
                        + " (" + reason + ")"
                        + "; remaining=" + quote.remainingQuantity()
                        + "; old price=" + quote.limitPrice()
                        + "; new target=" + targetPrice);
            }
        }

        List<Order> usableQuotes = existingQuotes.stream()
                .filter(o -> o.remainingQuantity().compareTo(MIN_RETAINED_QUOTE_QTY) >= 0)
                .filter(o -> o.limitPrice().compareTo(lowerBound) >= 0
                        && o.limitPrice().compareTo(upperBound) <= 0)
                .filter(o -> o.limitPrice().subtract(targetPrice).abs()
                        .divide(targetPrice, 8, RoundingMode.HALF_UP)
                        .compareTo(MAX_QUOTE_TARGET_DEVIATION) <= 0)
                .toList();

        if (usableQuotes.size() >= LIQUIDITY_MAX_QUOTES_PER_SIDE) {
            logDecision(bot, side + " quote ladder is full (" + usableQuotes.size()
                    + " usable levels inside reference band)");
            return;
        }

        boolean priceAlreadyQuoted = usableQuotes.stream().anyMatch(order ->
                order.limitPrice().subtract(targetPrice).abs()
                        .compareTo(new BigDecimal("0.02")) <= 0);
        if (priceAlreadyQuoted) {
            logDecision(bot, "MAINTAINED " + side + " quote near INR " + targetPrice);
            return;
        }

        // Size quotes from spendable balances only. Existing reservations are
        // already excluded from availableINR/availableCHIX by WalletService.
        WalletRepository.Wallet wallet;
        try (Connection conn = databaseManager.getConnection()) {
            wallet = walletRepository.findByUserId(conn, bot.userId())
                    .orElseThrow(() -> new IllegalStateException(
                            "Wallet not found for liquidity bot " + bot.userId()));
        }

        BigDecimal quantity;
        if (side == Order.Side.BUY) {
            if (targetPrice.compareTo(BigDecimal.ZERO) <= 0) return;
            BigDecimal affordable = wallet.availableINR()
                    .divide(targetPrice, 8, RoundingMode.DOWN);
            quantity = TARGET_LIQUIDITY_QUOTE_QTY.min(affordable);
        } else {
            quantity = TARGET_LIQUIDITY_QUOTE_QTY.min(wallet.availableCHIX());
        }

        quantity = quantity.setScale(8, RoundingMode.DOWN);
        if (quantity.compareTo(new BigDecimal("0.01000000")) < 0) {
            logDecision(bot, "INSUFFICIENT AVAILABLE BALANCE to add " + side + " liquidity");
            return;
        }

        MatchingEngine.ExecutionResult result = tradingService.placeOrder(
                bot.userId(), side, Order.OrderType.LIMIT, targetPrice, quantity);
        recordBotDecision(bot.id(), result.order().id(),
                "ADDED " + side + " liquidity level at INR " + targetPrice
                        + " for " + quantity + " CHIX");
        LOGGER.info("[BOT LIQUIDITY] added " + side + " level: "
                + quantity + " CHIX @ INR " + targetPrice);
    }

    private void executeMomentumBot(
            BotRepository.BotAccount bot,
            int[] executionsThisCycle,
            List<BigDecimal> recentPrices
    ) throws Exception {
        executeRandomBot(bot, executionsThisCycle, "MOMENTUM");
    }

    private void executeContrarianBot(
            BotRepository.BotAccount bot,
            int[] executionsThisCycle,
            List<BigDecimal> recentPrices
    ) throws Exception {
        executeRandomBot(bot, executionsThisCycle, "CONTRARIAN");
    }

    private void executeOpportunisticBot(
            BotRepository.BotAccount bot,
            int[] executionsThisCycle
    ) throws Exception {
        executeRandomBot(bot, executionsThisCycle, "OPPORTUNISTIC");
    }

    /**
     * Randomly chooses whether an enabled strategy attempts a trade and which
     * side it uses. Every order still passes through executeBoundedMarketOrder(),
     * preserving matching, wallet checks, price protection, cooldowns,
     * execution limits, reservations, settlement and ledger handling.
     */
    private void executeRandomBot(
            BotRepository.BotAccount bot,
            int[] executionsThisCycle,
            String strategyName
    ) throws Exception {
        if (ThreadLocalRandom.current().nextDouble() >= RANDOM_BOT_TRADE_PROBABILITY) {
            logDecision(bot, strategyName + " RANDOM HOLD: skipped this cycle");
            return;
        }

        Order.Side side = ThreadLocalRandom.current().nextBoolean()
                ? Order.Side.BUY
                : Order.Side.SELL;

        logDecision(bot, strategyName + " RANDOM TRADE ATTEMPT: " + side);
        executeBoundedMarketOrder(
                bot,
                side,
                strategyName + ": randomly selected " + side,
                executionsThisCycle
        );
    }

    /**
     * Executes a small market order against the best opposing order, whether
     * the counterparty is a human account or another bot. MatchingEngine still
     * prevents self-trading and performs normal reservations/settlement.
     */
    private void executeBoundedMarketOrder(
            BotRepository.BotAccount bot,
            Order.Side side,
            String reason,
            int[] executionsThisCycle
    ) throws Exception {
        if (executionsThisCycle[0] >= MAX_BOT_EXECUTIONS_PER_CYCLE) {
            logDecision(bot, "CYCLE LIMIT: maximum bot executions reached");
            return;
        }
        long now = System.currentTimeMillis();
        long last = lastBotExecutionAt.getOrDefault(bot.id(), 0L);
        if (now - last < BOT_EXECUTION_COOLDOWN_MS) {
            logDecision(bot, "WAITING: execution cooldown");
            return;
        }

        OrderBook book = tradingService.getMatchingEngine().getOrderBook();
        Order counterparty = side == Order.Side.BUY
                ? book.getBestAskExcludingUser(bot.userId())
                : book.getBestBidExcludingUser(bot.userId());

        if (counterparty == null || counterparty.limitPrice() == null
                || counterparty.limitPrice().compareTo(BigDecimal.ZERO) <= 0) {
            logDecision(bot, "NO MATCH: no opposing order currently available for " + side);
            return;
        }

        // Reject stale/outlier bot counterparties rather than printing a market
        // trade far away from the current exchange reference price.
        BigDecimal referencePrice = getStableReferencePrice();
        if (referencePrice != null && referencePrice.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal lowerBound = referencePrice.multiply(BigDecimal.ONE.subtract(MAX_REFERENCE_DEVIATION));
            BigDecimal upperBound = referencePrice.multiply(BigDecimal.ONE.add(MAX_REFERENCE_DEVIATION));
            BigDecimal counterpartyPrice = counterparty.limitPrice();
            if (counterpartyPrice.compareTo(lowerBound) < 0
                    || counterpartyPrice.compareTo(upperBound) > 0) {
                logDecision(bot, "PRICE GUARD: skipped " + side + " against stale/outlier order at INR "
                        + counterpartyPrice + "; reference INR " + referencePrice
                        + "; permitted range INR " + lowerBound + "–" + upperBound);
                return;
            }
        }

        BigDecimal valueLimitedQty = bot.maxOrderValue().divide(
                counterparty.limitPrice(), 8, RoundingMode.DOWN);
        double randomFactor = ThreadLocalRandom.current().nextDouble(0.25, 1.001);
        BigDecimal randomizedQty = BOT_MAX_EXECUTION_QUANTITY
                .multiply(BigDecimal.valueOf(randomFactor))
                .setScale(8, RoundingMode.DOWN);
        BigDecimal quantity = randomizedQty.min(valueLimitedQty)
                .setScale(8, RoundingMode.DOWN);
        if (quantity.compareTo(new BigDecimal("0.00000001")) < 0) {
            logDecision(bot, "NO TRADE: order value limit is too small");
            return;
        }

        MatchingEngine.ExecutionResult result = tradingService.placeOrder(
                bot.userId(), side, Order.OrderType.MARKET, null, quantity
        );
        if (result.trades().isEmpty()) {
            logDecision(bot, "NO FILL: market order did not match; quantity=" + quantity);
            return;
        }

        lastBotExecutionAt.put(bot.id(), now);
        executionsThisCycle[0]++;
        BigDecimal executedQty = result.trades().stream()
                .map(Trade::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        recordBotDecision(bot.id(), result.order().id(),
                reason + "; FILLED " + side + " " + executedQty + " CHIX"
                        + " in " + result.trades().size() + " trade(s)");
        LOGGER.info("[BOT TRADE] " + bot.strategy() + " " + side + " "
                + executedQty + " CHIX; orderId=" + result.order().id()
                + "; trades=" + result.trades().size());
    }

    private void logDecision(BotRepository.BotAccount bot, String reason) {
        LOGGER.info("[BOT " + bot.strategy() + "] " + reason);
        recordBotDecision(bot.id(), null, reason);
    }

    private void recordBotDecision(long botAccountId, Long orderId, String reason) {
        try (Connection conn = databaseManager.getConnection()) {
            String safeReason = reason == null ? "" : reason
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", " ");
            String metadata = "{\"reason\":\"" + safeReason + "\"}";
            botRepository.recordActivity(conn, botAccountId, orderId, metadata);
        } catch (SQLException e) {
            LOGGER.warning("Could not persist bot activity for bot " + botAccountId
                    + ": " + e.getMessage());
        }
    }
}
 