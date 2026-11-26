
package com.nectar.security;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

public final class PasswordService {

    private static final int SALT_LENGTH = 16;
    private static final int HASH_LENGTH = 32;

    private static final int MEMORY_COST = 65536;
    private static final int ITERATIONS = 3;
    private static final int PARALLELISM = 1;

    private final SecureRandom secureRandom = new SecureRandom();

    public String hashPassword(char[] password) {

        validatePassword(password);

        byte[] salt = new byte[SALT_LENGTH];
        secureRandom.nextBytes(salt);

        byte[] hash = generateHash(password, salt);

        return "$argon2id$v=19$m=" + MEMORY_COST
                + ",t=" + ITERATIONS
                + ",p=" + PARALLELISM
                + "$" + Base64.getEncoder().withoutPadding()
                        .encodeToString(salt)
                + "$" + Base64.getEncoder().withoutPadding()
                        .encodeToString(hash);
    }

    public boolean verifyPassword(
            char[] password,
            String storedHash
    ) {

        if (password == null || storedHash == null) {
            return false;
        }

        try {
            String[] parts = storedHash.split("\\$");

            if (parts.length != 6
                    || !"argon2id".equals(parts[1])
                    || !"v=19".equals(parts[2])
                    || !("m=" + MEMORY_COST + ",t=" + ITERATIONS
                            + ",p=" + PARALLELISM).equals(parts[3])) {
                return false;
            }

            byte[] salt = Base64.getDecoder().decode(parts[4]);
            byte[] expectedHash = Base64.getDecoder().decode(parts[5]);

            if (salt.length != SALT_LENGTH
                    || expectedHash.length != HASH_LENGTH) {
                return false;
            }

            byte[] actualHash = generateHash(password, salt);

            return MessageDigest.isEqual(
                    expectedHash,
                    actualHash
            );

        } catch (RuntimeException exception) {
            return false;
        }
    }

    private byte[] generateHash(char[] password, byte[] salt) {

        Argon2Parameters parameters = new Argon2Parameters.Builder(
                Argon2Parameters.ARGON2_id
        )
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withSalt(salt)
                .withMemoryAsKB(MEMORY_COST)
                .withIterations(ITERATIONS)
                .withParallelism(PARALLELISM)
                .build();

        Argon2BytesGenerator generator = new Argon2BytesGenerator();
        generator.init(parameters);

        byte[] hash = new byte[HASH_LENGTH];

        generator.generateBytes(password, hash);

        return hash;
    }

    private void validatePassword(char[] password) {

        if (password == null || password.length < 12) {
            throw new IllegalArgumentException(
                    "Password must contain at least 12 characters"
            );
        }

        if (password.length > 128) {
            throw new IllegalArgumentException(
                    "Password cannot exceed 128 characters"
            );
        }
    }
}
