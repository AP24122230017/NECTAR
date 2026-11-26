package com.nectar.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TotpServiceTest {

    private final TotpService totpService = new TotpService();

    @Test
    void shouldGenerateValidSecretAndVerifyCode() throws Exception {
        String secret = totpService.generateSecret();
        assertNotNull(secret);
        assertTrue(secret.length() >= 20);

        long nowSeconds = System.currentTimeMillis() / 1000;
        long timeStep = totpService.getCurrentTimeStep(nowSeconds);

        int codeInt = totpService.generateCodeForStep(secret, timeStep);
        String codeStr = String.format("%06d", codeInt);

        // Verify current code
        assertTrue(totpService.verifyCode(secret, codeStr, nowSeconds));

        // Verify rejected invalid code
        String wrongCode = String.format("%06d", (codeInt + 12345) % 1_000_000);
        assertFalse(totpService.verifyCode(secret, wrongCode, nowSeconds));
    }

    @Test
    void shouldAcceptCodeWithinDriftWindow() throws Exception {
        String secret = totpService.generateSecret();
        long nowSeconds = 1700000000L;
        long timeStep = totpService.getCurrentTimeStep(nowSeconds);

        // Previous step code (drift -30s)
        int prevCode = totpService.generateCodeForStep(secret, timeStep - 1);
        assertTrue(totpService.verifyCode(secret, String.format("%06d", prevCode), nowSeconds));

        // Next step code (drift +30s)
        int nextCode = totpService.generateCodeForStep(secret, timeStep + 1);
        assertTrue(totpService.verifyCode(secret, String.format("%06d", nextCode), nowSeconds));

        // Outside drift window (-60s)
        int farPrevCode = totpService.generateCodeForStep(secret, timeStep - 2);
        assertFalse(totpService.verifyCode(secret, String.format("%06d", farPrevCode), nowSeconds));
    }
}
