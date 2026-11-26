package com.nectar.trading;

import com.nectar.persistence.DatabaseManager;
import com.nectar.services.WalletService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

public final class MatchingEngine {

    private static final BigDecimal MAX_MARKET_SLIPPAGE = new BigDecimal("0.05"); // 5% maximum market-order slippage
    private static final Logger LOGGER = Logger.getLogger(MatchingEngine.class.getName());

    private final DatabaseManager databaseManager;
    private final OrderRepository orderRepository;
    private final WalletService walletService;
    private final OrderBook orderBook;

    public record ExecutionResult(
            Order order,
            List<Trade> trades
    ) {}

    public MatchingEngine(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.orderRepository = new OrderRepository();
        this.walletService = new WalletService(databaseManager);
        this.orderBook = new OrderBook();
        initializeFromDatabase();
    }

    public synchronized void initializeFromDatabase() {
        try (Connection connection = databaseManager.getConnection()) {
            orderBook.clear();
            List<Order> activeOrders = orderRepository.findActiveRestingOrders(connection);
            for (Order o : activeOrders) {
                orderBook.addOrder(o);
            }
        } catch (SQLException e) {
            System.err.println("Failed to load active orders from database: " + e.getMessage());
        }
    }

    public OrderBook getOrderBook() {
        return orderBook;
    }

    public synchronized ExecutionResult submitOrder(
            long userId,
            Order.Side side,
            Order.OrderType type,
            BigDecimal limitPrice,
            BigDecimal quantity
    ) throws SQLException {

        validateOrderInput(side, type, limitPrice, quantity);

        BigDecimal roundedQty = normalizeOrderValue(quantity, "Order quantity");
        BigDecimal roundedPrice = limitPrice != null
                ? normalizeOrderValue(limitPrice, "Limit price")
                : null;

        try (Connection conn = databaseManager.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Bot-to-bot matching is allowed. The order book still excludes
                // the incoming user's own resting orders to prevent self-trading.
                BigDecimal marketPriceGuard = null;
                if (type == Order.OrderType.MARKET) {
                    Order bestCounterparty = side == Order.Side.BUY
                            ? orderBook.getBestAskExcludingUser(userId)
                            : orderBook.getBestBidExcludingUser(userId);
                    if (bestCounterparty == null) {
                        throw new IllegalStateException(
                                "No eligible counterparty liquidity available for market order");
                    }
                    BigDecimal slippageFactor = side == Order.Side.BUY
                            ? BigDecimal.ONE.add(MAX_MARKET_SLIPPAGE)
                            : BigDecimal.ONE.subtract(MAX_MARKET_SLIPPAGE);
                    marketPriceGuard = bestCounterparty.limitPrice().multiply(slippageFactor);
                }

                // Pre-trade reservation
                BigDecimal reservationInr = BigDecimal.ZERO;
                if (side == Order.Side.BUY) {
                    if (type == Order.OrderType.LIMIT) {
                        reservationInr = roundedPrice.multiply(roundedQty).setScale(8, RoundingMode.CEILING);
                    } else { // MARKET
                        reservationInr = calculateMarketBuyReservation(
                                roundedQty, marketPriceGuard, userId);
                    }
                    walletService.reserveINR(conn, userId, reservationInr);
                } else { // SELL
                    walletService.reserveCHIX(conn, userId, roundedQty);
                }

                long sequenceNumber = orderRepository.getNextSequenceNumber(conn);
                long orderId = orderRepository.createOrder(
                        conn, userId, side, type, roundedPrice,
                        roundedQty, roundedQty, Order.OrderStatus.OPEN, sequenceNumber
                );

                BigDecimal remaining = roundedQty;
                List<Trade> trades = new ArrayList<>();
                BigDecimal consumedReservation = BigDecimal.ZERO;

                // Match only against eligible counterparties. The order book selects
                // price-time priority; MySQL supplies the authoritative remaining quantity.
                while (remaining.compareTo(BigDecimal.ZERO) > 0) {
                    Order bookCandidate;
                    if (side == Order.Side.BUY) {
                        Order bestAsk = orderBook.getBestAskExcludingUser(userId);
                        if (bestAsk == null) break;
                        if (type == Order.OrderType.LIMIT
                                && bestAsk.limitPrice().compareTo(roundedPrice) > 0) break;
                        if (type == Order.OrderType.MARKET
                                && bestAsk.limitPrice().compareTo(marketPriceGuard) > 0) break;
                        bookCandidate = bestAsk;
                    } else {
                        Order bestBid = orderBook.getBestBidExcludingUser(userId);
                        if (bestBid == null) break;
                        if (type == Order.OrderType.LIMIT
                                && bestBid.limitPrice().compareTo(roundedPrice) < 0) break;
                        if (type == Order.OrderType.MARKET
                                && bestBid.limitPrice().compareTo(marketPriceGuard) < 0) break;
                        bookCandidate = bestBid;
                    }

                    // Lock and reload the resting order. Never settle against a stale
                    // remaining quantity held only in the in-memory order book.
                    Order resting = orderRepository.findOrderByIdForUpdate(conn, bookCandidate.id())
                            .orElseThrow(() -> new SQLException(
                                    "Resting order not found: " + bookCandidate.id()));

                    if (!resting.isOpen()
                            || resting.remainingQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                        // The trade tape may prove that a legacy order was already
                        // completely filled even though an old order-book row remained.
                        // Remove that stale entry and continue to the next price level.
                        if (resting.status() == Order.OrderStatus.FILLED) {
                            orderBook.removeOrder(resting.id());
                            continue;
                        }
                        throw new SQLException("Stale order-book entry for order " + resting.id());
                    }
                    if (resting.limitPrice().compareTo(bookCandidate.limitPrice()) != 0
                            || resting.side() != bookCandidate.side()
                            || resting.userId() != bookCandidate.userId()) {
                        throw new SQLException("Order-book/database mismatch for order " + resting.id());
                    }

                    BigDecimal matchPrice = resting.limitPrice();
                    BigDecimal matchQty = remaining.min(resting.remainingQuantity());

                    long buyerId = side == Order.Side.BUY ? userId : resting.userId();
                    long sellerId = side == Order.Side.BUY ? resting.userId() : userId;
                    long buyOrderId = side == Order.Side.BUY ? orderId : resting.id();
                    long sellOrderId = side == Order.Side.BUY ? resting.id() : orderId;

                    BigDecimal reservedInrToConsume;
                    if (side == Order.Side.BUY) {
                        if (type == Order.OrderType.LIMIT) {
                            BigDecimal before = roundedPrice.multiply(remaining)
                                    .setScale(8, RoundingMode.CEILING);
                            BigDecimal after = roundedPrice.multiply(remaining.subtract(matchQty))
                                    .setScale(8, RoundingMode.CEILING);
                            reservedInrToConsume = before.subtract(after);
                        } else {
                            reservedInrToConsume = matchPrice.multiply(matchQty)
                                    .setScale(8, RoundingMode.CEILING);
                        }
                    } else {
                        BigDecimal before = resting.limitPrice().multiply(resting.remainingQuantity())
                                .setScale(8, RoundingMode.CEILING);
                        BigDecimal after = resting.limitPrice()
                                .multiply(resting.remainingQuantity().subtract(matchQty))
                                .setScale(8, RoundingMode.CEILING);
                        reservedInrToConsume = before.subtract(after);
                    }

                    // The wallet stores INR reservations in aggregate, not per order.
                    // Verify the aggregate covers every other open BUY LIMIT order plus
                    // this incoming BUY order's still-unfilled obligation. If legacy data
                    // is short, only available INR may top it up; other orders' reserves
                    // are never silently consumed.
                    BigDecimal requiredReservedTotal = orderRepository
                            .calculateOpenBuyReservationForUser(conn, buyerId, orderId);
                    if (side == Order.Side.BUY) {
                        BigDecimal incomingRemainingReservation;
                        if (type == Order.OrderType.LIMIT) {
                            incomingRemainingReservation = roundedPrice.multiply(remaining)
                                    .setScale(8, RoundingMode.CEILING);
                        } else {
                            incomingRemainingReservation = reservationInr.subtract(consumedReservation)
                                    .max(BigDecimal.ZERO).setScale(8, RoundingMode.CEILING);
                        }
                        requiredReservedTotal = requiredReservedTotal.add(incomingRemainingReservation);
                    }
                    walletService.ensureReservedINR(conn, buyerId, requiredReservedTotal);

                    walletService.settleTrade(
                            conn, buyerId, sellerId, matchPrice, matchQty,
                            buyOrderId, sellOrderId, reservedInrToConsume);

                    if (side == Order.Side.BUY && type == Order.OrderType.MARKET) {
                        consumedReservation = consumedReservation.add(reservedInrToConsume);
                    }

                    long tradeId = orderRepository.createTrade(
                            conn, buyOrderId, sellOrderId, buyerId, sellerId, matchPrice, matchQty);
                    trades.add(new Trade(
                            tradeId, buyOrderId, sellOrderId, buyerId, sellerId,
                            matchPrice, matchQty, Instant.now()));

                    BigDecimal restingRemaining = resting.remainingQuantity().subtract(matchQty);
                    Order.OrderStatus restingStatus = restingRemaining.compareTo(BigDecimal.ZERO) == 0
                            ? Order.OrderStatus.FILLED
                            : Order.OrderStatus.PARTIALLY_FILLED;
                    orderRepository.updateOrderRemainingAndStatus(
                            conn, resting.id(), restingRemaining, restingStatus);
                    // Update the in-memory book during this transaction so the next
                    // matching iteration advances to the next price-time order instead
                    // of selecting an already-filled stale candidate. On rollback the
                    // catch block rebuilds the book from committed database state.
                    if (restingStatus == Order.OrderStatus.FILLED) {
                        orderBook.removeOrder(resting.id());
                    } else {
                        orderBook.updateOrderRemaining(resting.id(), restingRemaining);
                    }

                    remaining = remaining.subtract(matchQty);
                }

                // Update incoming order status
                Order.OrderStatus incomingStatus;
                if (remaining.compareTo(BigDecimal.ZERO) == 0) {
                    incomingStatus = Order.OrderStatus.FILLED;
                } else if (remaining.compareTo(roundedQty) < 0) {
                    incomingStatus = Order.OrderStatus.PARTIALLY_FILLED;
                } else {
                    incomingStatus = Order.OrderStatus.OPEN;
                }

                // Market orders never rest on the book; release all unused reservation.
                if (type == Order.OrderType.MARKET && remaining.compareTo(BigDecimal.ZERO) > 0) {
                    incomingStatus = Order.OrderStatus.CANCELLED;
                    if (side == Order.Side.SELL) {
                        walletService.releaseCHIX(conn, userId, remaining);
                    }
                }
                if (type == Order.OrderType.MARKET
                        && side == Order.Side.BUY
                        && reservationInr.compareTo(consumedReservation) > 0) {
                    walletService.releaseINR(
                            conn, userId, reservationInr.subtract(consumedReservation));
                }

                orderRepository.updateOrderRemainingAndStatus(conn, orderId, remaining, incomingStatus);

                Order finalOrder = new Order(
                        orderId, userId, side, type, roundedPrice, roundedQty, remaining,
                        incomingStatus, sequenceNumber, Instant.now()
                );

                conn.commit();

                // The resting side of the in-memory book was advanced as each fill
                // was processed. The rollback path rebuilds it if this transaction fails.
                if (type == Order.OrderType.LIMIT && remaining.compareTo(BigDecimal.ZERO) > 0) {
                    orderBook.addOrder(finalOrder);
                }

                for (Trade trade : trades) {
                    LOGGER.info("[MATCHED TRADE] tradeId=" + trade.id()
                            + " priceINR=" + trade.executionPrice()
                            + " quantityCHIX=" + trade.quantity());
                }
                return new ExecutionResult(finalOrder, trades);

            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                initializeFromDatabase();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    public synchronized Order cancelOrder(long userId, long orderId) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Order order = orderRepository.findOrderByIdForUpdate(conn, orderId)
                        .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));

                if (order.userId() != userId) {
                    throw new SecurityException("You do not have permission to cancel this order");
                }

                if (!order.isOpen()) {
                    if (order.status() == Order.OrderStatus.FILLED) {
                        // findOrderByIdForUpdate may have reconciled a legacy stale
                        // remaining_quantity from the trade tape. Commit that repair.
                        conn.commit();
                        orderBook.removeOrder(orderId);
                        return order;
                    }
                    throw new IllegalStateException("Order is already " + order.status());
                }

                // Update DB status to CANCELLED
                orderRepository.updateOrderRemainingAndStatus(conn, orderId, order.remainingQuantity(), Order.OrderStatus.CANCELLED);

                // Release remaining reservation
                if (order.side() == Order.Side.BUY) {
                    BigDecimal releaseAmount = order.limitPrice().multiply(order.remainingQuantity())
                            .setScale(8, RoundingMode.CEILING);
                    walletService.releaseINR(conn, userId, releaseAmount);
                } else {
                    walletService.releaseCHIX(conn, userId, order.remainingQuantity());
                }

                conn.commit();
                orderBook.removeOrder(orderId);

                return new Order(
                        order.id(), order.userId(), order.side(), order.type(), order.limitPrice(),
                        order.originalQuantity(), order.remainingQuantity(), Order.OrderStatus.CANCELLED,
                        order.sequenceNumber(), order.createdAt()
                );

            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                initializeFromDatabase();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    private BigDecimal calculateMarketBuyReservation(
            BigDecimal quantity,
            BigDecimal maxPrice,
            long userId
    ) {
        BigDecimal needed = quantity;
        BigDecimal totalCost = BigDecimal.ZERO;

        // Reserve against every opposing ask within the configured slippage guard,
        // including orders placed by bots. Price-time priority is provided by OrderBook.
        for (Order ask : orderBook.getAsksList()) {
            if (ask.userId() == userId) continue;
            if (ask.limitPrice().compareTo(maxPrice) > 0) break;
            BigDecimal fill = needed.min(ask.remainingQuantity());
            totalCost = totalCost.add(fill.multiply(ask.limitPrice()).setScale(8, RoundingMode.CEILING));
            needed = needed.subtract(fill);
            if (needed.compareTo(BigDecimal.ZERO) <= 0) break;
        }
        return totalCost.setScale(8, RoundingMode.CEILING);
    }

    private BigDecimal normalizeOrderValue(BigDecimal value, String fieldName) {
        try {
            BigDecimal normalized = value.setScale(8, RoundingMode.UNNECESSARY);
            if (normalized.precision() > 20) {
                throw new IllegalArgumentException(fieldName + " exceeds the supported range");
            }
            return normalized;
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(fieldName + " supports at most 8 decimal places", e);
        }
    }

    private void validateOrderInput(
            Order.Side side,
            Order.OrderType type,
            BigDecimal limitPrice,
            BigDecimal quantity
    ) {
        if (side == null || type == null) {
            throw new IllegalArgumentException("Order side and order type are required");
        }
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Order quantity must be positive");
        }
        if (type == Order.OrderType.LIMIT) {
            if (limitPrice == null || limitPrice.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Limit price must be positive for LIMIT orders");
            }
        } else {
            if (limitPrice != null) {
                throw new IllegalArgumentException("Market orders cannot have a limit price");
            }
        }
    }
}
