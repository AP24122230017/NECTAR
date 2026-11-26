package com.nectar.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.OptionalLong;

/**
 * RFC 6238 Time-based One-Time Password (TOTP) implementation.
 * Compatible with Google Authenticator, Microsoft Authenticator, and standard TOTP apps.
 */
public final class TotpService {

    private static final String CRYPTO_ALGO = "HmacSHA1";
    private static final int TIME_STEP_SECONDS = 30;
    private static final int DIGITS = 6;
    private static final int MODULUS = 1_000_000;
    private static final String BASE32_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private final SecureRandom secureRandom = new SecureRandom();

    public String generateSecret() {
        byte[] bytes = new byte[20]; // 160-bit secret
        secureRandom.nextBytes(bytes);
        return encodeBase32(bytes);
    }

    public boolean verifyCode(String base32Secret, String inputCode, long currentEpochSeconds) {
        return getMatchingTimeStep(base32Secret, inputCode, currentEpochSeconds).isPresent();
    }

    public OptionalLong getMatchingTimeStep(String base32Secret, String inputCode, long currentEpochSeconds) {
        if (base32Secret == null || inputCode == null || inputCode.length() != DIGITS) {
            return OptionalLong.empty();
        }

        try {
            int code = Integer.parseInt(inputCode.trim());
            long currentTimeStep = currentEpochSeconds / TIME_STEP_SECONDS;

            // Allow 1 step backward and 1 step forward (clock drift tolerance +/- 30s)
            for (int offset = -1; offset <= 1; offset++) {
                long step = currentTimeStep + offset;
                if (generateCodeForStep(base32Secret, step) == code) {
                    return OptionalLong.of(step);
                }
            }
            return OptionalLong.empty();
        } catch (Exception e) {
            return OptionalLong.empty();
        }
    }

    public long getCurrentTimeStep(long currentEpochSeconds) {
        return currentEpochSeconds / TIME_STEP_SECONDS;
    }

    public String getOtpAuthUri(String username, String base32Secret) {
        return String.format(
                "otpauth://totp/NECTAR:%s?secret=%s&issuer=NECTAR&digits=6&period=30",
                username, base32Secret
        );
    }

    public int generateCodeForStep(String base32Secret, long timeStep) throws GeneralSecurityException {
        byte[] key = decodeBase32(base32Secret);
        byte[] data = ByteBuffer.allocate(8).putLong(timeStep).array();

        Mac mac = Mac.getInstance(CRYPTO_ALGO);
        mac.init(new SecretKeySpec(key, CRYPTO_ALGO));
        byte[] hash = mac.doFinal(data);

        int offset = hash[hash.length - 1] & 0x0F;
        int binary = ((hash[offset] & 0x7F) << 24)
                | ((hash[offset + 1] & 0xFF) << 16)
                | ((hash[offset + 2] & 0xFF) << 8)
                | (hash[offset + 3] & 0xFF);

        return binary % MODULUS;
    }

    private static String encodeBase32(byte[] data) {
        StringBuilder sb = new StringBuilder();
        int buffer = 0;
        int bitsLeft = 0;

        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                sb.append(BASE32_CHARS.charAt((buffer >> (bitsLeft - 5)) & 31));
                bitsLeft -= 5;
            }
        }
        if (bitsLeft > 0) {
            sb.append(BASE32_CHARS.charAt((buffer << (5 - bitsLeft)) & 31));
        }
        return sb.toString();
    }

    private static byte[] decodeBase32(String base32) {
        String clean = base32.toUpperCase().replaceAll("[^A-Z2-7]", "");
        int buffer = 0;
        int bitsLeft = 0;
        byte[] result = new byte[clean.length() * 5 / 8];
        int count = 0;

        for (int i = 0; i < clean.length(); i++) {
            int val = BASE32_CHARS.indexOf(clean.charAt(i));
            if (val < 0) continue;
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                result[count++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xFF);
                bitsLeft -= 8;
            }
        }
        return result;
    }
}
