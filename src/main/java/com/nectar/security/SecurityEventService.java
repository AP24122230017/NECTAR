
package com.nectar.security;

import com.nectar.persistence.DatabaseManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Service for logging security events and enforcing login rate-limiting
 * and brute force protection.
 */
public final class SecurityEventService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final long LOCKOUT_DURATION_MS = 15 * 60 * 1000;

    // 2FA rate-limiting thresholds.
    private static final int MAX_2FA_ATTEMPTS_PER_IP = 5;
    private static final int MAX_2FA_ATTEMPTS_PER_USER = 10;

    // Cleanup runs at most once every 60 seconds.
    private static final long CLEANUP_INTERVAL_MS = 60_000;

    private final DatabaseManager databaseManager;

    private static class AttemptRecord {
        volatile int failures;
        volatile long lastAttemptTime;
    }

    private final Map<String, AttemptRecord> loginAttempts =
            new ConcurrentHashMap<>();

    private final Map<String, AttemptRecord> twoFaIpAttempts =
            new ConcurrentHashMap<>();

    private final Map<String, AttemptRecord> twoFaUserAttempts =
            new ConcurrentHashMap<>();

    private final AtomicLong lastCleanupTime = new AtomicLong(0);

    public record SecurityEvent(
            long id,
            String eventType,
            Long userId,
            String ipAddress,
            String severity,
            String correlationId,
            String metadata,
            String createdAt
    ) {}

    public SecurityEventService(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    // -------------------------------------------------------------------------
    // Login rate limiting
    // -------------------------------------------------------------------------

    public boolean isLoginRateLimited(String identifier) {
        cleanupExpiredAttempts();

        if (identifier == null) {
            return false;
        }

        String key = identifier.toLowerCase().trim();
        AttemptRecord record = loginAttempts.get(key);

        if (record == null) {
            return false;
        }

        long now = System.currentTimeMillis();

        if (now - record.lastAttemptTime > LOCKOUT_DURATION_MS) {
            loginAttempts.remove(key, record);
            return false;
        }

        return record.failures >= MAX_FAILED_ATTEMPTS;
    }

    public void recordFailedLogin(
            String identifier,
            String ipAddress,
            Long userId
    ) {
        cleanupExpiredAttempts();

        if (identifier != null) {
            String key = identifier.toLowerCase().trim();

            loginAttempts.compute(key, (k, existing) -> {
                long now = System.currentTimeMillis();

                if (existing == null
                        || now - existing.lastAttemptTime > LOCKOUT_DURATION_MS) {

                    AttemptRecord record = new AttemptRecord();
                    record.failures = 1;
                    record.lastAttemptTime = now;

                    return record;
                } else {
                    existing.failures++;
                    existing.lastAttemptTime = now;

                    return existing;
                }
            });
        }

        logSecurityEvent(
                "LOGIN_FAILURE",
                userId,
                ipAddress,
                "WARNING",
                UUID.randomUUID().toString(),
                "{\"identifier\":\""
                        + (identifier != null
                        ? identifier.replaceAll("\"", "")
                        : "")
                        + "\"}"
        );
    }

    public void recordSuccessfulLogin(
            String identifier,
            String ipAddress,
            Long userId
    ) {
        if (identifier != null) {
            loginAttempts.remove(identifier.toLowerCase().trim());
        }

        logSecurityEvent(
                "LOGIN_SUCCESS",
                userId,
                ipAddress,
                "INFO",
                UUID.randomUUID().toString(),
                "{\"identifier\":\""
                        + (identifier != null
                        ? identifier.replaceAll("\"", "")
                        : "")
                        + "\"}"
        );
    }

    // -------------------------------------------------------------------------
    // 2FA rate limiting
    // -------------------------------------------------------------------------

    /**
     * Returns true if the user/IP combination or the user account
     * has reached its 2FA verification failure threshold.
     */
    public boolean is2FaRateLimited(long userId, String ip) {
        cleanupExpiredAttempts();

        String userIpKey = userId + ":" + normalizeIp(ip);
        String userKey = String.valueOf(userId);

        return isAttemptLocked(
                twoFaIpAttempts,
                userIpKey,
                MAX_2FA_ATTEMPTS_PER_IP
        ) || isAttemptLocked(
                twoFaUserAttempts,
                userKey,
                MAX_2FA_ATTEMPTS_PER_USER
        );
    }

    /**
     * Records a failed 2FA verification attempt.
     */
    public void record2FaFailure(
            long userId,
            String ip,
            String preAuthTokenCorrelation
    ) {
        cleanupExpiredAttempts();

        String userIpKey = userId + ":" + normalizeIp(ip);
        String userKey = String.valueOf(userId);

        incrementAttemptRecord(twoFaIpAttempts, userIpKey);
        incrementAttemptRecord(twoFaUserAttempts, userKey);

        logSecurityEvent(
                "2FA_BRUTE_FORCE_ATTEMPT",
                userId,
                ip,
                "WARNING",
                preAuthTokenCorrelation != null
                        ? preAuthTokenCorrelation
                        : UUID.randomUUID().toString(),
                "{}"
        );
    }

    /**
     * Clears 2FA attempt counters for the given user after successful verification.
     */
    public void clear2FaAttempts(long userId, String ip) {
        twoFaIpAttempts.remove(userId + ":" + normalizeIp(ip));
        twoFaUserAttempts.remove(String.valueOf(userId));
    }

    // -------------------------------------------------------------------------
    // Security event logging
    // -------------------------------------------------------------------------

    public void logSecurityEvent(
            String eventType,
            Long userId,
            String ipAddress,
            String severity,
            String correlationId,
            String metadataJson
    ) {
        try (Connection connection = databaseManager.getConnection()) {

            String sql = """
                    INSERT INTO security_events (
                        event_type,
                        user_id,
                        ip_address,
                        severity,
                        correlation_id,
                        event_metadata
                    ) VALUES (?, ?, ?, ?, ?, ?)
                    """;

            try (PreparedStatement statement =
                         connection.prepareStatement(sql)) {

                statement.setString(1, eventType);

                if (userId != null) {
                    statement.setLong(2, userId);
                } else {
                    statement.setNull(2, Types.BIGINT);
                }

                statement.setString(
                        3,
                        ipAddress != null ? ipAddress : "127.0.0.1"
                );

                statement.setString(
                        4,
                        severity != null ? severity : "INFO"
                );

                statement.setString(
                        5,
                        correlationId != null
                                ? correlationId
                                : UUID.randomUUID().toString()
                );

                statement.setString(
                        6,
                        metadataJson != null ? metadataJson : "{}"
                );

                statement.executeUpdate();
            }

        } catch (SQLException e) {
            System.err.println(
                    "Failed to log security event: " + e.getMessage()
            );
        }
    }

    // -------------------------------------------------------------------------
    // Security event retrieval
    // -------------------------------------------------------------------------

    public List<SecurityEvent> getRecentEvents(int limit)
            throws SQLException {

        try (Connection connection = databaseManager.getConnection()) {

            String sql = """
                    SELECT id, event_type, user_id, ip_address, severity,
                           correlation_id, event_metadata, created_at
                    FROM security_events
                    ORDER BY created_at DESC, id DESC
                    LIMIT ?
                    """;

            try (PreparedStatement statement =
                         connection.prepareStatement(sql)) {

                statement.setInt(1, Math.min(Math.max(limit, 1), 200));

                try (ResultSet rs = statement.executeQuery()) {

                    List<SecurityEvent> events = new ArrayList<>();

                    while (rs.next()) {
                        long userIdVal = rs.getLong("user_id");
                        Long userId = rs.wasNull() ? null : userIdVal;

                        events.add(new SecurityEvent(
                                rs.getLong("id"),
                                rs.getString("event_type"),
                                userId,
                                rs.getString("ip_address"),
                                rs.getString("severity"),
                                rs.getString("correlation_id"),
                                rs.getString("event_metadata"),
                                rs.getTimestamp("created_at")
                                        .toInstant()
                                        .toString()
                        ));
                    }

                    return events;
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    /**
     * Removes expired attempt records periodically.
     *
     * Cleanup is triggered by rate-limiting activity and runs
     * at most once every 60 seconds.
     */
    private void cleanupExpiredAttempts() {
        long now = System.currentTimeMillis();
        long lastCleanup = lastCleanupTime.get();

        if (now - lastCleanup < CLEANUP_INTERVAL_MS) {
            return;
        }

        if (!lastCleanupTime.compareAndSet(lastCleanup, now)) {
            return;
        }

        cleanupMap(loginAttempts, now);
        cleanupMap(twoFaIpAttempts, now);
        cleanupMap(twoFaUserAttempts, now);
    }

    /**
     * Removes records whose last attempt was more than 15 minutes ago.
     */
    private void cleanupMap(
            Map<String, AttemptRecord> map,
            long now
    ) {
        map.entrySet().removeIf(entry ->
                now - entry.getValue().lastAttemptTime
                        > LOCKOUT_DURATION_MS
        );
    }

    /**
     * Checks whether a particular attempt record has reached its threshold.
     */
    private boolean isAttemptLocked(
            Map<String, AttemptRecord> map,
            String key,
            int maxFailures
    ) {
        AttemptRecord record = map.get(key);

        if (record == null) {
            return false;
        }

        long now = System.currentTimeMillis();

        if (now - record.lastAttemptTime > LOCKOUT_DURATION_MS) {
            map.remove(key, record);
            return false;
        }

        return record.failures >= maxFailures;
    }

    /**
     * Increments an attempt record or creates a new one.
     */
    private void incrementAttemptRecord(
            Map<String, AttemptRecord> map,
            String key
    ) {
        map.compute(key, (k, existing) -> {

            long now = System.currentTimeMillis();

            if (existing == null
                    || now - existing.lastAttemptTime > LOCKOUT_DURATION_MS) {

                AttemptRecord record = new AttemptRecord();
                record.failures = 1;
                record.lastAttemptTime = now;

                return record;

            } else {
                existing.failures++;
                existing.lastAttemptTime = now;

                return existing;
            }
        });
    }

    /**
     * Normalizes IP addresses used as rate-limit keys.
     */
    private static String normalizeIp(String ip) {
        return (ip != null && !ip.isBlank())
                ? ip.trim()
                : "unknown";
    }
}
