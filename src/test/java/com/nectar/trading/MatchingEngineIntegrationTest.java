package com.nectar.trading;

import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.WalletRepository;
import com.nectar.services.AuthService;
import com.nectar.services.WalletService;
import com.nectar.testutil.TestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "NECTAR_TEST_DB_URL", matches = ".+")
class MatchingEngineIntegrationTest {

    private static DatabaseManager databaseManager;
    private static AuthService authService;
    private static TradingService tradingService;
    private static WalletService walletService;

    @BeforeAll
    static void setUp() throws Exception {
        databaseManager = TestDatabase.createManager();
        authService = new AuthService(databaseManager);
        tradingService = new TradingService(databaseManager);
        walletService = new WalletService(databaseManager);

        try (Connection conn = databaseManager.getConnection()) {
            OrderRepository orderRepo = new OrderRepository();
            var restingOrders = orderRepo.findActiveRestingOrders(conn);
            if (!restingOrders.isEmpty()) {
                throw new IllegalStateException(
                        "Matching-engine integration tests require an isolated database with no open orders");
            }
        }
    }

    @AfterAll
    static void tearDown() {
        if (databaseManager != null) {
            databaseManager.close();
        }
    }

    @Test
    void shouldExecuteLimitOrderMatchWithPartialFill() throws Exception {
        String uid1 = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String uid2 = UUID.randomUUID().toString().replace("-", "").substring(0, 10);

        AuthService.AuthResult seller = authService.register("trd_s_" + uid1, uid1 + "@nectar.edu", "NectarSecure2026!".toCharArray());
        AuthService.AuthResult buyer = authService.register("trd_b_" + uid2, uid2 + "@nectar.edu", "NectarSecure2026!".toCharArray());

        long sellerId = seller.user().id();
        long buyerId = buyer.user().id();

        // Give seller 10 CHIX to trade
        try (Connection conn = databaseManager.getConnection()) {
            WalletRepository walletRepo = new WalletRepository();
            walletRepo.updateBalances(conn, sellerId, new BigDecimal("50000.00000000"), BigDecimal.ZERO, new BigDecimal("10.00000000"), BigDecimal.ZERO, 0);
            walletRepo.insertLedgerEntry(conn, UUID.randomUUID().toString(), "USER", sellerId, "CHIX", "CREDIT", new BigDecimal("10.00000000"), "GRANT", "TEST");
        }

        // 1. Seller places resting LIMIT SELL: 10 CHIX @ 1,200 INR
        MatchingEngine.ExecutionResult sellRes = tradingService.placeOrder(
                sellerId, Order.Side.SELL, Order.OrderType.LIMIT, new BigDecimal("1200.00000000"), new BigDecimal("10.00000000")
        );
        assertEquals(Order.OrderStatus.OPEN, sellRes.order().status());
        assertTrue(sellRes.trades().isEmpty(), "Resting order on empty book generates no immediate trades");

        // 2. Buyer places LIMIT BUY for 4 CHIX @ 1,250 INR (compatible price >= 1,200)
        MatchingEngine.ExecutionResult buyRes = tradingService.placeOrder(
                buyerId, Order.Side.BUY, Order.OrderType.LIMIT, new BigDecimal("1250.00000000"), new BigDecimal("4.00000000")
        );
        assertEquals(Order.OrderStatus.FILLED, buyRes.order().status(), "Buyer order should be completely filled");
        assertEquals(1, buyRes.trades().size());

        Trade trade = buyRes.trades().get(0);
        assertEquals(0, new BigDecimal("1200.00000000").compareTo(trade.executionPrice()), "Execution price must be resting order price (1,200)");
        assertEquals(0, new BigDecimal("4.00000000").compareTo(trade.quantity()));

        // Check Seller: partially filled, remaining 6 CHIX
        var sellerOpenOrders = tradingService.getUserOpenOrders(sellerId);
        assertFalse(sellerOpenOrders.isEmpty());
        Order openSell = sellerOpenOrders.get(0);
        assertEquals(Order.OrderStatus.PARTIALLY_FILLED, openSell.status());
        assertEquals(0, new BigDecimal("6.00000000").compareTo(openSell.remainingQuantity()));

        // Check Buyer Wallet: 50,000 - (1,200 * 4) = 45,200 INR, 4 CHIX
        WalletRepository.Wallet buyerWallet = walletService.getWallet(buyerId);
        assertEquals(0, new BigDecimal("45200.00000000").compareTo(buyerWallet.availableINR()));
        assertEquals(0, new BigDecimal("4.00000000").compareTo(buyerWallet.availableCHIX()));

        // 3. Seller cancels the remaining 6 CHIX order
        Order cancelledOrder = tradingService.cancelOrder(sellerId, openSell.id());
        assertEquals(Order.OrderStatus.CANCELLED, cancelledOrder.status());

        // Seller reserved CHIX should be released back to available CHIX (6 CHIX released)
        WalletRepository.Wallet sellerWallet = walletService.getWallet(sellerId);
        assertEquals(0, new BigDecimal("6.00000000").compareTo(sellerWallet.availableCHIX()));
        assertEquals(0, BigDecimal.ZERO.compareTo(sellerWallet.reservedCHIX()));
        assertEquals(0, new BigDecimal("54800.00000000").compareTo(sellerWallet.availableINR())); // 50,000 + 4,800
    }

    @Test
    void shouldRejectOrderWithInsufficientBalance() throws Exception {
        String uid = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        AuthService.AuthResult user = authService.register("nobal_" + uid, uid + "@nectar.edu", "NectarSecure2026!".toCharArray());

        // Try to buy 100 CHIX at 1,000 INR (requires 100,000 INR, but user only has 50,000 INR)
        assertThrows(IllegalStateException.class, () ->
                tradingService.placeOrder(
                        user.user().id(), Order.Side.BUY, Order.OrderType.LIMIT,
                        new BigDecimal("1000.00000000"), new BigDecimal("100.00000000")
                )
        );

        // Try to sell 5 CHIX without having any CHIX
        assertThrows(IllegalStateException.class, () ->
                tradingService.placeOrder(
                        user.user().id(), Order.Side.SELL, Order.OrderType.LIMIT,
                        new BigDecimal("1000.00000000"), new BigDecimal("5.00000000")
                )
        );
    }

    @Test
    void shouldReleaseUnusedReservationAndCancelUnfilledMarketBuyRemainder() throws Exception {
        String sellerKey = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String buyerKey = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        AuthService.AuthResult seller = authService.register(
                "mkt_s_" + sellerKey, sellerKey + "@nectar.edu", "NectarSecure2026!".toCharArray());
        AuthService.AuthResult buyer = authService.register(
                "mkt_b_" + buyerKey, buyerKey + "@nectar.edu", "NectarSecure2026!".toCharArray());

        try (Connection conn = databaseManager.getConnection()) {
            WalletRepository walletRepo = new WalletRepository();
            walletRepo.updateBalances(
                    conn, seller.user().id(), new BigDecimal("50000.00000000"), BigDecimal.ZERO,
                    new BigDecimal("2.00000000"), BigDecimal.ZERO, 0);
            walletRepo.insertLedgerEntry(
                    conn, UUID.randomUUID().toString(), "USER", seller.user().id(), "CHIX", "CREDIT",
                    new BigDecimal("2.00000000"), "GRANT", "MARKET_TEST");
        }

        tradingService.placeOrder(
                seller.user().id(), Order.Side.SELL, Order.OrderType.LIMIT,
                new BigDecimal("1000.00000000"), new BigDecimal("2.00000000"));

        MatchingEngine.ExecutionResult result = tradingService.placeOrder(
                buyer.user().id(), Order.Side.BUY, Order.OrderType.MARKET, null,
                new BigDecimal("3.00000000"));

        assertEquals(Order.OrderStatus.CANCELLED, result.order().status());
        assertEquals(1, result.trades().size());

        WalletRepository.Wallet buyerWallet = walletService.getWallet(buyer.user().id());
        assertEquals(0, new BigDecimal("48000.00000000").compareTo(buyerWallet.availableINR()));
        assertEquals(0, BigDecimal.ZERO.compareTo(buyerWallet.reservedINR()));
        assertEquals(0, new BigDecimal("2.00000000").compareTo(buyerWallet.availableCHIX()));
        assertTrue(tradingService.getUserOpenOrders(buyer.user().id()).isEmpty());
    }

    @Test
    void shouldReleaseMarketBuyPriceBufferAfterFullFill() throws Exception {
        String sellerKey = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String buyerKey = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        AuthService.AuthResult seller = authService.register(
                "mfull_s_" + sellerKey, sellerKey + "@nectar.edu", "NectarSecure2026!".toCharArray());
        AuthService.AuthResult buyer = authService.register(
                "mfull_b_" + buyerKey, buyerKey + "@nectar.edu", "NectarSecure2026!".toCharArray());

        try (Connection conn = databaseManager.getConnection()) {
            WalletRepository walletRepo = new WalletRepository();
            walletRepo.updateBalances(
                    conn, seller.user().id(), new BigDecimal("50000.00000000"), BigDecimal.ZERO,
                    new BigDecimal("1.00000000"), BigDecimal.ZERO, 0);
            walletRepo.insertLedgerEntry(
                    conn, UUID.randomUUID().toString(), "USER", seller.user().id(), "CHIX", "CREDIT",
                    new BigDecimal("1.00000000"), "GRANT", "MARKET_TEST");
        }

        tradingService.placeOrder(
                seller.user().id(), Order.Side.SELL, Order.OrderType.LIMIT,
                new BigDecimal("1000.00000000"), new BigDecimal("1.00000000"));
        MatchingEngine.ExecutionResult result = tradingService.placeOrder(
                buyer.user().id(), Order.Side.BUY, Order.OrderType.MARKET, null,
                new BigDecimal("1.00000000"));

        assertEquals(Order.OrderStatus.FILLED, result.order().status());
        WalletRepository.Wallet buyerWallet = walletService.getWallet(buyer.user().id());
        assertEquals(0, BigDecimal.ZERO.compareTo(buyerWallet.reservedINR()));
        assertEquals(0, new BigDecimal("49000.00000000").compareTo(buyerWallet.availableINR()));
    }
}
