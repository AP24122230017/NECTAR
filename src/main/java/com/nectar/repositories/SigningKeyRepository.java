package com.nectar.repositories;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

public final class SigningKeyRepository {

    public record SigningKey(
            long id,
            long userId,
            String keyId,
            String algorithm,
            String publicKey,
            String status
    ) {}

    public long registerKey(
            Connection connection,
            long userId,
            String keyId,
            String algorithm,
            String publicKey
    ) throws SQLException {
        // Rotate any existing active keys for this user
        String rotateSql = """
                UPDATE user_signing_keys
                SET status = 'ROTATED', rotated_at = CURRENT_TIMESTAMP(6)
                WHERE user_id = ? AND status = 'ACTIVE'
                """;
        try (PreparedStatement statement = connection.prepareStatement(rotateSql)) {
            statement.setLong(1, userId);
            statement.executeUpdate();
        }

        String insertSql = """
                INSERT INTO user_signing_keys (user_id, key_id, algorithm, public_key, status)
                VALUES (?, ?, ?, ?, 'ACTIVE')
                """;
        try (PreparedStatement statement = connection.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, userId);
            statement.setString(2, keyId);
            statement.setString(3, algorithm != null ? algorithm : "ECDSA-P256");
            statement.setString(4, publicKey);
            statement.executeUpdate();

            try (ResultSet rs = statement.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
                throw new SQLException("Failed to obtain generated ID for signing key");
            }
        }
    }

    public Optional<SigningKey> findActiveKeyByUserId(Connection connection, long userId) throws SQLException {
        String sql = """
                SELECT id, user_id, key_id, algorithm, public_key, status
                FROM user_signing_keys
                WHERE user_id = ? AND status = 'ACTIVE'
                ORDER BY created_at DESC
                LIMIT 1
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new SigningKey(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getString("key_id"),
                        rs.getString("algorithm"),
                        rs.getString("public_key"),
                        rs.getString("status")
                ));
            }
        }
    }
}
