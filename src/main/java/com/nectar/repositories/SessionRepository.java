
package com.nectar.repositories;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

public final class SessionRepository {

    public record Session(
            long userId,
            Instant expiresAt
    ) {}

    public record AdminSession(
            long id,
            long userId,
            String username,
            String role,
            Instant createdAt,
            Instant expiresAt,
            Instant lastActivityAt
    ) {}

    public void create(
            Connection connection,
            String tokenHash,
            long userId,
            Instant expiresAt
    ) throws SQLException {

        String sql = """
                INSERT INTO sessions (token_hash, user_id, expires_at)
                VALUES (?, ?, ?)
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, tokenHash);
            statement.setLong(2, userId);
            statement.setTimestamp(3, Timestamp.from(expiresAt));
            statement.executeUpdate();
        }
    }

    public Optional<Session> findValidSession(
            Connection connection,
            String tokenHash
    ) throws SQLException {

        String sql = """
                SELECT user_id, expires_at
                FROM sessions
                WHERE token_hash = ?
                  AND revoked = FALSE
                  AND expires_at > CURRENT_TIMESTAMP(6)
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, tokenHash);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return Optional.empty();
                }

                return Optional.of(new Session(
                        result.getLong("user_id"),
                        result.getTimestamp("expires_at").toInstant()
                ));
            }
        }
    }

    public OptionalLong findActiveSessionId(
            Connection connection,
            String tokenHash
    ) throws SQLException {

        String sql = """
                SELECT id
                FROM sessions
                WHERE token_hash = ?
                  AND revoked = FALSE
                  AND expires_at > CURRENT_TIMESTAMP(6)
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, tokenHash);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return OptionalLong.empty();
                }

                return OptionalLong.of(result.getLong("id"));
            }
        }
    }

    public List<AdminSession> findActiveSessions(
            Connection connection
    ) throws SQLException {

        String sql = """
                SELECT s.id,
                       s.user_id,
                       u.username,
                       u.role,
                       s.created_at,
                       s.expires_at,
                       s.last_activity_at
                FROM sessions s
                INNER JOIN users u ON u.id = s.user_id
                WHERE s.revoked = FALSE
                  AND s.expires_at > CURRENT_TIMESTAMP(6)
                ORDER BY s.last_activity_at DESC
                """;

        List<AdminSession> sessions = new ArrayList<>();

        try (PreparedStatement statement =
                     connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {

            while (result.next()) {
                sessions.add(new AdminSession(
                        result.getLong("id"),
                        result.getLong("user_id"),
                        result.getString("username"),
                        result.getString("role"),
                        result.getTimestamp("created_at").toInstant(),
                        result.getTimestamp("expires_at").toInstant(),
                        result.getTimestamp("last_activity_at").toInstant()
                ));
            }
        }

        return sessions;
    }

    public boolean revokeById(
            Connection connection,
            long sessionId
    ) throws SQLException {

        String sql = """
                UPDATE sessions
                SET revoked = TRUE
                WHERE id = ?
                  AND revoked = FALSE
                  AND expires_at > CURRENT_TIMESTAMP(6)
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, sessionId);
            return statement.executeUpdate() == 1;
        }
    }

    public void updateActivity(
            Connection connection,
            String tokenHash
    ) throws SQLException {

        String sql = """
                UPDATE sessions
                SET last_activity_at = CURRENT_TIMESTAMP(6)
                WHERE token_hash = ?
                  AND revoked = FALSE
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, tokenHash);
            statement.executeUpdate();
        }
    }

    public void revoke(
            Connection connection,
            String tokenHash
    ) throws SQLException {

        String sql = """
                UPDATE sessions
                SET revoked = TRUE
                WHERE token_hash = ?
                  AND revoked = FALSE
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, tokenHash);
            statement.executeUpdate();
        }
    }
}
