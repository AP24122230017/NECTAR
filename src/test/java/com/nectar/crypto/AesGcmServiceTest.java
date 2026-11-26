package com.nectar.crypto;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class AesGcmServiceTest {

    private final AesGcmService aesGcmService = new AesGcmService();

    @Test
    void shouldEncryptAndDecryptPlaintextCorrectly() {
        String plaintext = "NectarVerySecretTOTPKey_2026";
        String aad = "user:42";

        String ciphertext = aesGcmService.encryptString(plaintext, aad);
        assertNotNull(ciphertext);
        assertNotEquals(plaintext, ciphertext);

        String decrypted = aesGcmService.decryptString(ciphertext, aad);
        assertEquals(plaintext, decrypted);
    }

    @Test
    void shouldGenerateUniqueIVForSamePlaintext() {
        String plaintext = "RepeatedSecretText";
        String aad = "context:auth";

        String enc1 = aesGcmService.encryptString(plaintext, aad);
        String enc2 = aesGcmService.encryptString(plaintext, aad);

        assertNotEquals(enc1, enc2, "AES-GCM must use a fresh random IV per encryption");
        assertEquals(plaintext, aesGcmService.decryptString(enc1, aad));
        assertEquals(plaintext, aesGcmService.decryptString(enc2, aad));
    }

    @Test
    void shouldFailDecryptionWhenAADIsMismatch() {
        String plaintext = "SecretPayload";
        String correctAad = "user:10";
        String wrongAad = "user:11";

        String ciphertext = aesGcmService.encryptString(plaintext, correctAad);

        assertThrows(SecurityException.class, () ->
                aesGcmService.decryptString(ciphertext, wrongAad)
        );
    }

    @Test
    void shouldFailDecryptionWhenCiphertextIsTampered() {
        String plaintext = "IntegrityProtectedData";
        String aad = "audit";

        byte[] encrypted = aesGcmService.encrypt(plaintext.getBytes(StandardCharsets.UTF_8), aad.getBytes(StandardCharsets.UTF_8));
        // Tamper with last byte (part of authentication tag)
        encrypted[encrypted.length - 1] ^= 0x01;

        assertThrows(SecurityException.class, () ->
                aesGcmService.decrypt(encrypted, aad.getBytes(StandardCharsets.UTF_8))
        );
    }
}
