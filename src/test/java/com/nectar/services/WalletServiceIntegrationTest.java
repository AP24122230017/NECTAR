package com.nectar.services;

import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.WalletRepository;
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
class WalletServiceIntegrationTest {

    private static DatabaseManager databaseManager;
    private static AuthService authService;
    private static WalletService walletService;

    @BeforeAll
    static void setUp() {
        databaseManager = TestDatabase.createManager();
        authService = new AuthService(databaseManager);
        walletService = new WalletService(databaseManager);
    }

    @AfterAll
    static void tearDown() {
        if (databaseManager != null) {
            databaseManager.close();
        }
    }

    @Test
    void shouldReserveAndReleaseFundsCorrectly() throws Exception {
        String uid = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        AuthService.AuthResult user = authService.register("wlt_" + uid, uid + "@nectar.edu", "NectarSecure2026!".toCharArray());
        long userId = user.user().id();

        try (Connection conn = databaseManager.getConnection()) {
            conn.setAutoCommit(false);
            // Reserve 10,000 INR
            walletService.reserveINR(conn, userId, new BigDecimal("10000.00000000"));
            conn.commit();

            WalletRepository.Wallet w1 = walletService.getWallet(userId);
            assertEquals(0, new BigDecimal("40000.00000000").compareTo(w1.availableINR()));
            assertEquals(0, new BigDecimal("10000.00000000").compareTo(w1.reservedINR()));

            // Release 4,000 INR
            conn.setAutoCommit(false);
            walletService.releaseINR(conn, userId, new BigDecimal("4000.00000000"));
            conn.commit();

            WalletRepository.Wallet w2 = walletService.getWallet(userId);
            assertEquals(0, new BigDecimal("44000.00000000").compareTo(w2.availableINR()));
            assertEquals(0, new BigDecimal("6000.00000000").compareTo(w2.reservedINR()));

            // Attempt over-reservation (more than available)
            conn.setAutoCommit(false);
            assertThrows(IllegalStateException.class, () ->
                    walletService.reserveINR(conn, userId, new BigDecimal("50000.00000000"))
            );
            conn.rollback();
        }
    }

    @Test
    void shouldSettleTradeWithPriceImprovementAndReconcile() throws Exception {
        String uid1 = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String uid2 = UUID.randomUUID().toString().replace("-", "").substring(0, 10);

        AuthService.AuthResult buyer = authService.register("byr_" + uid1, uid1 + "@nectar.edu", "NectarSecure2026!".toCharArray());
        AuthService.AuthResult seller = authService.register("slr_" + uid2, uid2 + "@nectar.edu", "NectarSecure2026!".toCharArray());

        long buyerId = buyer.user().id();
        long sellerId = seller.user().id();

        try (Connection conn = databaseManager.getConnection()) {
            conn.setAutoCommit(false);

            // Give seller 10 CHIX to sell
            WalletRepository walletRepo = new WalletRepository();
            walletRepo.updateBalances(conn, sellerId, new BigDecimal("50000.00000000"), BigDecimal.ZERO, new BigDecimal("10.00000000"), BigDecimal.ZERO, 0);
            // Insert ledger entry for seller grant of CHIX
            walletRepo.insertLedgerEntry(conn, UUID.randomUUID().toString(), "USER", sellerId, "CHIX", "CREDIT", new BigDecimal("10.00000000"), "GRANT", "TEST_GRANT");

            // Buyer places limit order at 1,050 INR for 2 CHIX -> reserves 2,100 INR
            walletService.reserveINR(conn, buyerId, new BigDecimal("2100.00000000"));

            // Seller places sell order for 2 CHIX at 1,000 INR -> reserves 2 CHIX
            walletService.reserveCHIX(conn, sellerId, new BigDecimal("2.00000000"));

            conn.commit();

            // Match executes at resting price 1,000 INR!
            // Buyer had reserved 1,050 * 2 = 2,100 INR. Actual cost = 1,000 * 2 = 2,000 INR.
            // Buyer should get 100 INR price improvement refunded to available INR!
            conn.setAutoCommit(false);
            walletService.settleTrade(
                    conn, buyerId, sellerId,
                    new BigDecimal("1000.00000000"),
                    new BigDecimal("2.00000000"),
                    101L, 102L,
                    new BigDecimal("1050.00000000")
            );
            conn.commit();

            // Verify Buyer:
            // Started 50,000 INR. Reserved 2,100. Settled: cost 2,000, refunded 100 -> Available 48,000 INR, Reserved 0, CHIX 2.0
            WalletRepository.Wallet buyerWallet = walletService.getWallet(buyerId);
            assertEquals(0, new BigDecimal("48000.00000000").compareTo(buyerWallet.availableINR()));
            assertEquals(0, BigDecimal.ZERO.compareTo(buyerWallet.reservedINR()));
            assertEquals(0, new BigDecimal("2.00000000").compareTo(buyerWallet.availableCHIX()));

            // Verify Seller:
            // Started 50,000 INR + 10 CHIX. Reserved 2 CHIX. Settled: received 2,000 INR -> Available 52,000 INR, CHIX 8.0
            WalletRepository.Wallet sellerWallet = walletService.getWallet(sellerId);
            assertEquals(0, new BigDecimal("52000.00000000").compareTo(sellerWallet.availableINR()));
            assertEquals(0, new BigDecimal("8.00000000").compareTo(sellerWallet.availableCHIX()));

            // Verify Ledger Reconciliation for both users
            WalletService.ReconciliationResult buyerRecon = walletService.reconcile(buyerId);
            assertTrue(buyerRecon.isBalanced(), "Buyer wallet must reconcile with ledger entries");

            WalletService.ReconciliationResult sellerRecon = walletService.reconcile(sellerId);
            assertTrue(sellerRecon.isBalanced(), "Seller wallet must reconcile with ledger entries");
        }
    }
}
