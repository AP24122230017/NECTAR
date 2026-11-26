package com.nectar.repositories;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class NotificationRepository {

    public record Notification(
            long id,
            long userId,
            String category,
            String title,
            String message,
            boolean isRead,
            Instant createdAt
    ) {}

    public long createNotification(
            Connection connection,
            long userId,
            String category,
            String title,
            String message
    ) throws SQLException {

        String sql = """
                INSERT INTO notifications (
                    user_id, category, title, message
                ) VALUES (?, ?, ?, ?)
                """;

        try (PreparedStatement statement = connection.prepareStatement(
                sql, Statement.RETURN_GENERATED_KEYS)) {

            statement.setLong(1, userId);
            statement.setString(2, category);
            statement.setString(3, title);
            statement.setString(4, message);

            statement.executeUpdate();

            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException(
                            "Failed to generate notification ID"
                    );
                }

                return keys.getLong(1);
            }
        }
    }

    public List<Notification> findByUserId(
            Connection connection,
            long userId,
            int limit
    ) throws SQLException {

        String sql = """
                SELECT id, user_id, category, title,
                       message, is_read, created_at
                FROM notifications
                WHERE user_id = ?
                ORDER BY created_at DESC, id DESC
                LIMIT ?
                """;

        List<Notification> notifications = new ArrayList<>();

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, userId);
            statement.setInt(2, Math.min(Math.max(limit, 1), 100));

            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    notifications.add(mapNotification(rs));
                }
            }
        }

        return notifications;
    }

    public long countUnread(
            Connection connection,
            long userId
    ) throws SQLException {

        String sql = """
                SELECT COUNT(*)
                FROM notifications
                WHERE user_id = ? AND is_read = FALSE
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, userId);

            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    public boolean markAsRead(
            Connection connection,
            long userId,
            long notificationId
    ) throws SQLException {

        String sql = """
                UPDATE notifications
                SET is_read = TRUE
                WHERE id = ? AND user_id = ?
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, notificationId);
            statement.setLong(2, userId);

            return statement.executeUpdate() > 0;
        }
    }

    public int markAllAsRead(
            Connection connection,
            long userId
    ) throws SQLException {

        String sql = """
                UPDATE notifications
                SET is_read = TRUE
                WHERE user_id = ? AND is_read = FALSE
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, userId);

            return statement.executeUpdate();
        }
    }

    private Notification mapNotification(
            ResultSet rs
    ) throws SQLException {

        Timestamp timestamp = rs.getTimestamp("created_at");

        return new Notification(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("category"),
                rs.getString("title"),
                rs.getString("message"),
                rs.getBoolean("is_read"),
                timestamp.toInstant()
        );
    }
}
