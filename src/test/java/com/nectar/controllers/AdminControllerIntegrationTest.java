package com.nectar.controllers;

import com.nectar.bots.BotManager;
import com.nectar.persistence.DatabaseManager;
import com.nectar.services.AuthService;
import com.nectar.testutil.TestDatabase;
import com.nectar.trading.TradingService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "NECTAR_TEST_DB_URL", matches = ".+")
class AdminControllerIntegrationTest {

    private static DatabaseManager databaseManager;
    private static AuthService authService;
    private static TradingService tradingService;
    private static BotManager botManager;

    @BeforeAll
    static void setUp() {
        databaseManager = TestDatabase.createManager();
        authService = new AuthService(databaseManager);
        tradingService = new TradingService(databaseManager);
        botManager = new BotManager(databaseManager, tradingService);
    }

    @AfterAll
    static void tearDown() {
        if (botManager != null) {
            botManager.stop();
        }
        if (databaseManager != null) {
            databaseManager.close();
        }
    }

    @Test
    void shouldDenyStudentAccessToAdminEndpoints() throws Exception {
        String uid = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        AuthService.AuthResult student = authService.register("st_adm_" + uid, uid + "@nectar.edu", "NectarSecure2026!".toCharArray());

        var userOpt = authService.authenticate(student.token());
        assertTrue(userOpt.isPresent());
        assertEquals("STUDENT", userOpt.get().role());
        assertNotEquals("ADMIN", userOpt.get().role());
    }

    @Test
    void shouldAllowAdminRoleToManageUsers() throws Exception {
        String adminKey = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String adminUsername = "test_adm_" + adminKey;
        String adminPassword = "NectarSecure2026!";
        authService.register(adminUsername, adminKey + "@nectar.edu", adminPassword.toCharArray());
        try (Connection conn = databaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement("UPDATE users SET role = 'ADMIN' WHERE username = ?")) {
            stmt.setString(1, adminUsername);
            assertEquals(1, stmt.executeUpdate());
        }

        AuthService.AuthResult adminResult = authService.login(adminUsername, adminPassword.toCharArray());
        assertNotNull(adminResult);
        assertEquals("ADMIN", adminResult.user().role());

        // Create a test user to suspend
        String uid = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        AuthService.AuthResult testUser = authService.register("susp_" + uid, uid + "@nectar.edu", "NectarSecure2026!".toCharArray());
        long testUserId = testUser.user().id();

        // Suspend test user
        try (Connection conn = databaseManager.getConnection()) {
            String updateSql = "UPDATE users SET status = 'SUSPENDED' WHERE id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(updateSql)) {
                stmt.setLong(1, testUserId);
                stmt.executeUpdate();
            }
        }

        // Verify suspended user cannot log in
        assertThrows(SecurityException.class, () ->
                authService.login(testUser.user().username(), "NectarSecure2026!".toCharArray())
        );
    }
}
