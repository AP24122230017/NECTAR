package com.nectar.services;

import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.NotificationRepository;
import com.nectar.repositories.NotificationRepository.Notification;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;

public final class NotificationService {

    private static final Set<String> ALLOWED_CATEGORIES = Set.of(
            "TRADE",
            "ORDER",
            "WALLET",
            "TRANSFER",
            "SECURITY",
            "SYSTEM"
    );

    private final DatabaseManager databaseManager;
    private final NotificationRepository notificationRepository;

    public NotificationService(
            DatabaseManager databaseManager,
            NotificationRepository notificationRepository
    ) {
        this.databaseManager = databaseManager;
        this.notificationRepository = notificationRepository;
    }

    public long createNotification(
            long userId,
            String category,
            String title,
            String message
    ) throws SQLException {

        if (userId <= 0) {
            throw new IllegalArgumentException("Invalid user ID");
        }

        String normalizedCategory = validateCategory(category);
        validateText(title, 150, "Notification title");
        validateText(message, 1000, "Notification message");

        try (Connection connection = databaseManager.getConnection()) {
            return notificationRepository.createNotification(
                    connection,
                    userId,
                    normalizedCategory,
                    title.trim(),
                    message.trim()
            );
        }
    }

    public List<Notification> getNotifications(
            long userId,
            int limit
    ) throws SQLException {

        validateUserId(userId);

        try (Connection connection = databaseManager.getConnection()) {
            return notificationRepository.findByUserId(
                    connection,
                    userId,
                    limit
            );
        }
    }

    public long getUnreadCount(long userId) throws SQLException {

        validateUserId(userId);

        try (Connection connection = databaseManager.getConnection()) {
            return notificationRepository.countUnread(
                    connection,
                    userId
            );
        }
    }

    public boolean markAsRead(
            long userId,
            long notificationId
    ) throws SQLException {

        validateUserId(userId);

        if (notificationId <= 0) {
            throw new IllegalArgumentException(
                    "Invalid notification ID"
            );
        }

        try (Connection connection = databaseManager.getConnection()) {
            return notificationRepository.markAsRead(
                    connection,
                    userId,
                    notificationId
            );
        }
    }

    public int markAllAsRead(long userId) throws SQLException {

        validateUserId(userId);

        try (Connection connection = databaseManager.getConnection()) {
            return notificationRepository.markAllAsRead(
                    connection,
                    userId
            );
        }
    }

    private void validateUserId(long userId) {

        if (userId <= 0) {
            throw new IllegalArgumentException("Invalid user ID");
        }
    }

    private String validateCategory(String category) {

        if (category == null || category.isBlank()) {
            throw new IllegalArgumentException(
                    "Notification category is required"
            );
        }

        String normalized = category.trim().toUpperCase();

        if (!ALLOWED_CATEGORIES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Unsupported notification category"
            );
        }

        return normalized;
    }

    private void validateText(
            String value,
            int maximumLength,
            String fieldName
    ) {

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    fieldName + " is required"
            );
        }

        if (value.trim().length() > maximumLength) {
            throw new IllegalArgumentException(
                    fieldName + " exceeds maximum length of "
                            + maximumLength
            );
        }
    }
}
