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
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "NECTAR_TEST_DB_URL", matches = ".+")
class AuthServiceIntegrationTest {

    private static DatabaseManager databaseManager;
    private static AuthService authService;
    private static WalletRepository walletRepository;

    @BeforeAll
    static void setUp() {
        databaseManager = TestDatabase.createManager();
        authService = new AuthService(databaseManager);
        walletRepository = new WalletRepository();
    }

    @AfterAll
    static void tearDown() {
        if (databaseManager != null) {
            databaseManager.close();
        }
    }

    @Test
    void shouldRegisterUserAndCreateInitialWallet() throws SQLException {
        String uniqueSuffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String username = "stu_" + uniqueSuffix;
        String email = username + "@nectar.edu";
        char[] password = "NectarSecure2026!".toCharArray();

        AuthService.AuthResult result = authService.register(username, email, password);

        assertNotNull(result);
        assertNotNull(result.token());
        assertEquals(username, result.user().username());
        assertEquals("STUDENT", result.user().role());
        assertEquals("ACTIVE", result.user().status());

        // Verify wallet
        try (Connection connection = databaseManager.getConnection()) {
            Optional<WalletRepository.Wallet> walletOpt =
                    walletRepository.findByUserId(connection, result.user().id());
            assertTrue(walletOpt.isPresent());

            WalletRepository.Wallet wallet = walletOpt.get();
            assertEquals(0, new BigDecimal("50000.00000000").compareTo(wallet.availableINR()));
            assertEquals(0, BigDecimal.ZERO.compareTo(wallet.reservedINR()));
            assertEquals(0, BigDecimal.ZERO.compareTo(wallet.availableCHIX()));
            assertEquals(0, BigDecimal.ZERO.compareTo(wallet.reservedCHIX()));

            // Verify ledger entries
            var ledgerEntries = walletRepository.findLedgerByUserId(connection, result.user().id());
            assertFalse(ledgerEntries.isEmpty());
            assertEquals("INITIAL_GRANT", ledgerEntries.get(0).referenceType());
            assertEquals("CREDIT", ledgerEntries.get(0).direction());
            assertEquals(0, new BigDecimal("50000.00000000").compareTo(ledgerEntries.get(0).amount()));
        }

        // Test login
        AuthService.AuthResult loginResult = authService.login(username, "NectarSecure2026!".toCharArray());
        assertNotNull(loginResult);
        assertEquals(result.user().id(), loginResult.user().id());

        // Test authentication via token
        var userOpt = authService.authenticate(loginResult.token());
        assertTrue(userOpt.isPresent());
        assertEquals(result.user().id(), userOpt.get().id());

        // Test logout
        authService.logout(loginResult.token());
        var userAfterLogout = authService.authenticate(loginResult.token());
        assertTrue(userAfterLogout.isEmpty());
    }

    @Test
    void shouldRejectDuplicateRegistration() {
        String uniqueSuffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String username = "dup_" + uniqueSuffix;
        String email = username + "@nectar.edu";
        char[] password = "NectarSecure2026!".toCharArray();

        assertDoesNotThrow(() -> authService.register(username, email, password));

        // Attempt duplicate username
        assertThrows(IllegalArgumentException.class, () ->
                authService.register(username, "other_" + email, "NectarSecure2026!".toCharArray())
        );

        // Attempt duplicate email
        assertThrows(IllegalArgumentException.class, () ->
                authService.register("other_" + username, email, "NectarSecure2026!".toCharArray())
        );
    }
}
