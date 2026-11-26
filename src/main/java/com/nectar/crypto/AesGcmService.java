package com.nectar.crypto;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Provides AES-256-GCM encryption and decryption.
 * Enforces a fresh 96-bit (12-byte) random nonce per encryption operation.
 * Supports Authenticated Additional Data (AAD) for contextual authentication.
 */
public final class AesGcmService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12; // 96 bits
    private static final int GCM_TAG_LENGTH = 128; // 128 bits auth tag
    private static final int KEY_LENGTH_BYTES = 32; // 256 bits

    private final SecretKey masterKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public AesGcmService() {
        this.masterKey = resolveMasterKey();
    }

    public AesGcmService(SecretKey secretKey) {
        if (secretKey == null || secretKey.getEncoded().length != KEY_LENGTH_BYTES) {
            throw new IllegalArgumentException("Key must be 256 bits (32 bytes)");
        }
        this.masterKey = secretKey;
    }

    public byte[] encrypt(byte[] plaintext, byte[] aad) {
        if (plaintext == null) {
            throw new IllegalArgumentException("Plaintext cannot be null");
        }

        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec parameterSpec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
            cipher.init(Cipher.ENCRYPT_MODE, masterKey, parameterSpec);

            if (aad != null && aad.length > 0) {
                cipher.updateAAD(aad);
            }

            byte[] ciphertext = cipher.doFinal(plaintext);

            // Output format: [12-byte IV][Ciphertext + Tag]
            ByteBuffer buffer = ByteBuffer.allocate(iv.length + ciphertext.length);
            buffer.put(iv);
            buffer.put(ciphertext);
            return buffer.array();

        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to encrypt data with AES-256-GCM", e);
        }
    }

    public byte[] decrypt(byte[] encryptedData, byte[] aad) {
        if (encryptedData == null || encryptedData.length < GCM_IV_LENGTH + (GCM_TAG_LENGTH / 8)) {
            throw new IllegalArgumentException("Invalid encrypted payload length");
        }

        try {
            ByteBuffer buffer = ByteBuffer.wrap(encryptedData);
            byte[] iv = new byte[GCM_IV_LENGTH];
            buffer.get(iv);

            byte[] ciphertext = new byte[buffer.remaining()];
            buffer.get(ciphertext);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec parameterSpec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
            cipher.init(Cipher.DECRYPT_MODE, masterKey, parameterSpec);

            if (aad != null && aad.length > 0) {
                cipher.updateAAD(aad);
            }

            return cipher.doFinal(ciphertext);

        } catch (GeneralSecurityException e) {
            throw new SecurityException("Failed to decrypt AES-256-GCM payload: authentication failed or corrupted data", e);
        }
    }

    public String encryptString(String plaintext, String aad) {
        if (plaintext == null) return null;
        byte[] aadBytes = aad != null ? aad.getBytes(StandardCharsets.UTF_8) : null;
        byte[] encrypted = encrypt(plaintext.getBytes(StandardCharsets.UTF_8), aadBytes);
        return Base64.getEncoder().encodeToString(encrypted);
    }

    public String decryptString(String base64Encrypted, String aad) {
        if (base64Encrypted == null) return null;
        byte[] aadBytes = aad != null ? aad.getBytes(StandardCharsets.UTF_8) : null;
        byte[] decrypted = decrypt(Base64.getDecoder().decode(base64Encrypted), aadBytes);
        return new String(decrypted, StandardCharsets.UTF_8);
    }

    private static SecretKey resolveMasterKey() {
        String envKey = System.getenv("NECTAR_ENCRYPTION_KEY");
        byte[] keyBytes;
        if (envKey != null && !envKey.isBlank()) {
            try {
                MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
                keyBytes = sha256.digest(envKey.trim().getBytes(StandardCharsets.UTF_8));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        } else {
            // Deterministic academic development key derived safely
            try {
                MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
                keyBytes = sha256.digest("NECTAR_DEV_SECRET_KEY_ACADEMIC_2026".getBytes(StandardCharsets.UTF_8));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
        return new SecretKeySpec(keyBytes, "AES");
    }
}
