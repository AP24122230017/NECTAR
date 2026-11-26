
package com.nectar.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordServiceTest {

    private final PasswordService passwordService =
            new PasswordService();

    @Test
    void shouldHashAndVerifyPassword() {

        char[] password = "NectarSecure123!".toCharArray();

        String hash = passwordService.hashPassword(password);

        assertNotNull(hash);
        assertTrue(hash.startsWith("$argon2id$"));

        assertTrue(
                passwordService.verifyPassword(password, hash)
        );
    }

    @Test
    void shouldRejectIncorrectPassword() {

        String hash = passwordService.hashPassword(
                "NectarSecure123!".toCharArray()
        );

        assertFalse(
                passwordService.verifyPassword(
                        "WrongPassword123!".toCharArray(),
                        hash
                )
        );
    }

    @Test
    void shouldGenerateDifferentHashesForSamePassword() {

        char[] password = "NectarSecure123!".toCharArray();

        String firstHash = passwordService.hashPassword(password);
        String secondHash = passwordService.hashPassword(password);

        assertNotEquals(firstHash, secondHash);

        assertTrue(passwordService.verifyPassword(password, firstHash));
        assertTrue(passwordService.verifyPassword(password, secondHash));
    }

    @Test
    void shouldRejectShortPasswords() {

        assertThrows(
                IllegalArgumentException.class,
                () -> passwordService.hashPassword(
                        "short".toCharArray()
                )
        );
    }
}
