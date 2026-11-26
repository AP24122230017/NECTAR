package com.nectar.services;

import com.nectar.persistence.DatabaseManager;
import com.nectar.security.TotpService;
import com.nectar.testutil.TestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "NECTAR_TEST_DB_URL", matches = ".+")
class TotpAndRateLimitIntegrationTest {

    private static DatabaseManager databaseManager;
    private static AuthService authService;
    private static TotpService totpService;

    @BeforeAll
    static void setUp() {
        databaseManager = TestDatabase.createManager();
        authService = new AuthService(databaseManager);
        totpService = new TotpService();
    }

    @AfterAll
    static void tearDown() {
        if (databaseManager != null) {
            databaseManager.close();
        }
    }

    @Test
    void shouldCompleteFullTotpLifecycle() throws Exception {
        String uid = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String username = "totp_" + uid;
        String email = username + "@nectar.edu";
        char[] password = "NectarSecure2026!".toCharArray();

        AuthService.AuthResult regResult = authService.register(username, email, password);
        long userId = regResult.user().id();

        // 1. Setup TOTP
        AuthService.TotpSetupData setupData = authService.setupTotp(userId);
        assertNotNull(setupData.secret());
        assertTrue(setupData.otpAuthUri().contains(username));

        // 2. Generate valid code and enable TOTP
        long nowSeconds = Instant.now().getEpochSecond();
        long timeStep = totpService.getCurrentTimeStep(nowSeconds);
        int validCodeInt = totpService.generateCodeForStep(setupData.secret(), timeStep);
        String validCode = String.format("%06d", validCodeInt);

        boolean enabled = authService.enableTotp(userId, validCode);
        assertTrue(enabled, "Valid TOTP code should successfully enable 2FA");

        // 3. Login now requires 2FA
        AuthService.LoginResult loginRes = authService.login(username, "NectarSecure2026!".toCharArray(), "127.0.0.1");
        assertTrue(loginRes.requires2FA(), "Login must require 2FA after TOTP is enabled");
        assertNotNull(loginRes.preAuthToken());
        assertNull(loginRes.authResult());

        // 4. Submit invalid 2FA code
        assertThrows(SecurityException.class, () ->
                authService.verify2Fa(loginRes.preAuthToken(), "000000", "127.0.0.1")
        );

        // 5. Submit valid 2FA code (use step + 1 to avoid replay check of previously used step)
        int step1CodeInt = totpService.generateCodeForStep(setupData.secret(), timeStep + 1);
        String step1Code = String.format("%06d", step1CodeInt);

        AuthService.AuthResult finalSession = authService.verify2Fa(loginRes.preAuthToken(), step1Code, "127.0.0.1");
        assertNotNull(finalSession);
        assertEquals(userId, finalSession.user().id());
    }

    @Test
    void shouldEnforceLoginRateLimitingAfterRepeatedFailures() {
        String uid = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String username = "rl_" + uid;
        String email = username + "@nectar.edu";

        assertDoesNotThrow(() ->
                authService.register(username, email, "NectarSecure2026!".toCharArray())
        );

        // Attempt 5 bad logins
        for (int i = 0; i < 5; i++) {
            assertThrows(SecurityException.class, () ->
                    authService.login(username, "WrongPass123!".toCharArray(), "127.0.0.1")
            );
        }

        // 6th attempt should be blocked by rate limiter
        SecurityException ex = assertThrows(SecurityException.class, () ->
                authService.login(username, "NectarSecure2026!".toCharArray(), "127.0.0.1")
        );
        assertTrue(ex.getMessage().contains("Too many failed login attempts"));
    }
}
