
package com.nectar.repositories;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

public final class TotpRepository {

    public record UserTotp(
            long userId,
            byte[] encryptedSecret,
            boolean enabled,
            String keyVersion,
            Long lastAcceptedTimeStep
    ) {}

    public Optional<UserTotp> findByUserId(
            Connection connection,
            long userId
    ) throws SQLException {

        return findByUserIdInternal(
                connection,
                userId,
                false
        );
    }

    /**
     * Retrieves the TOTP record while holding an exclusive row lock.
     * Must be called inside an explicit transaction.
     */
    public Optional<UserTotp> findByUserIdForUpdate(
            Connection connection,
            long userId
    ) throws SQLException {

        return findByUserIdInternal(
                connection,
                userId,
                true
        );
    }

    private Optional<UserTotp> findByUserIdInternal(
            Connection connection,
            long userId,
            boolean forUpdate
    ) throws SQLException {

        String sql = """
                SELECT user_id, encrypted_secret, enabled,
                       key_version, last_accepted_time_step
                FROM user_totp
                WHERE user_id = ?
                """
                + (forUpdate ? " FOR UPDATE" : "");

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, userId);

            try (ResultSet rs = statement.executeQuery()) {

                if (!rs.next()) {
                    return Optional.empty();
                }

                long lastStep =
                        rs.getLong("last_accepted_time_step");

                Long nullableStep =
                        rs.wasNull() ? null : lastStep;

                return Optional.of(new UserTotp(
                        rs.getLong("user_id"),
                        rs.getBytes("encrypted_secret"),
                        rs.getBoolean("enabled"),
                        rs.getString("key_version"),
                        nullableStep
                ));
            }
        }
    }

    /**
     * Inserts or replaces a TOTP secret.
     *
     * Replacing a secret resets the replay-prevention state so that
     * the new secret does not inherit the previous secret's time-step.
     */
    public void upsertSecret(
            Connection connection,
            long userId,
            byte[] encryptedSecret,
            boolean enabled,
            String keyVersion
    ) throws SQLException {

        String sql = """
                INSERT INTO user_totp (
                    user_id,
                    encrypted_secret,
                    enabled,
                    key_version
                )
                VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    encrypted_secret = VALUES(encrypted_secret),
                    enabled = VALUES(enabled),
                    key_version = VALUES(key_version),
                    last_accepted_time_step = NULL
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, userId);
            statement.setBytes(2, encryptedSecret);
            statement.setBoolean(3, enabled);
            statement.setString(4, keyVersion);

            statement.executeUpdate();
        }
    }

    public void updateLastAcceptedTimeStep(
            Connection connection,
            long userId,
            long timeStep
    ) throws SQLException {

        String sql = """
                UPDATE user_totp
                SET last_accepted_time_step = ?
                WHERE user_id = ?
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, timeStep);
            statement.setLong(2, userId);

            statement.executeUpdate();
        }
    }

    /**
     * Atomically accepts a TOTP time-step only if it is newer
     * than the previously accepted time-step.
     *
     * Returns 1 if accepted, otherwise 0.
     */
    public int compareAndSetTimeStep(
            Connection connection,
            long userId,
            long newTimeStep
    ) throws SQLException {

        String sql = """
                UPDATE user_totp
                SET last_accepted_time_step = ?
                WHERE user_id = ?
                  AND (
                      last_accepted_time_step IS NULL
                      OR last_accepted_time_step < ?
                  )
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, newTimeStep);
            statement.setLong(2, userId);
            statement.setLong(3, newTimeStep);

            return statement.executeUpdate();
        }
    }

    public void setEnabled(
            Connection connection,
            long userId,
            boolean enabled
    ) throws SQLException {

        String sql = """
                UPDATE user_totp
                SET enabled = ?
                WHERE user_id = ?
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setBoolean(1, enabled);
            statement.setLong(2, userId);

            statement.executeUpdate();
        }
    }
}
