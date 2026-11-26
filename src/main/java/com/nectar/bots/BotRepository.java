package com.nectar.bots;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.HashSet;
import java.util.Set;

public final class BotRepository {

    public record BotAccount(
            long id,
            long userId,
            String username,
            String strategy,
            boolean enabled,
            BigDecimal maxOrderValue,
            BigDecimal maxExposure
    ) {}

    public record BotActivity(
            long id,
            long botAccountId,
            String strategy,
            Long orderId,
            String decisionMetadata,
            Instant createdAt
    ) {}

    public long registerBotAccount(
            Connection connection,
            long userId,
            String strategy,
            boolean enabled,
            BigDecimal maxOrderValue,
            BigDecimal maxExposure
    ) throws SQLException {

        String sql = """
                INSERT INTO bot_accounts (
                    user_id, strategy, enabled, max_order_value, max_exposure
                ) VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    enabled = VALUES(enabled),
                    max_order_value = VALUES(max_order_value),
                    max_exposure = VALUES(max_exposure)
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, userId);
            statement.setString(2, strategy);
            statement.setBoolean(3, enabled);
            statement.setBigDecimal(4, maxOrderValue);
            statement.setBigDecimal(5, maxExposure);
            statement.executeUpdate();

            try (ResultSet rs = statement.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
            }
        }

        // If updated, query ID
        String querySql = "SELECT id FROM bot_accounts WHERE user_id = ? AND strategy = ?";
        try (PreparedStatement statement = connection.prepareStatement(querySql)) {
            statement.setLong(1, userId);
            statement.setString(2, strategy);
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
                throw new SQLException("Failed to resolve bot account ID");
            }
        }
    }

    public List<BotAccount> findAllBots(Connection connection) throws SQLException {
        String sql = """
                SELECT b.id, b.user_id, u.username, b.strategy, b.enabled,
                       b.max_order_value, b.max_exposure
                FROM bot_accounts b
                JOIN users u ON b.user_id = u.id
                ORDER BY b.id ASC
                """;

        List<BotAccount> bots = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                bots.add(new BotAccount(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getString("username"),
                        rs.getString("strategy"),
                        rs.getBoolean("enabled"),
                        rs.getBigDecimal("max_order_value"),
                        rs.getBigDecimal("max_exposure")
                ));
            }
        }
        return bots;
    }

    /** Returns the user IDs registered as automated bot accounts. */
    public Set<Long> findBotUserIds(Connection connection) throws SQLException {
        String sql = "SELECT user_id FROM bot_accounts";
        Set<Long> ids = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) ids.add(rs.getLong("user_id"));
        }
        return ids;
    }


    /**
     * Recent executions that include at least one non-bot participant.
     * Bot-to-bot trades are intentionally excluded from the bot price anchor.
     */
    public List<BigDecimal> findRecentExternalTradePrices(Connection connection, int limit) throws SQLException {
        String sql = """
                SELECT t.execution_price
                FROM trades t
                WHERE NOT (
                    EXISTS (SELECT 1 FROM bot_accounts b WHERE b.user_id = t.buyer_user_id)
                    AND EXISTS (SELECT 1 FROM bot_accounts b WHERE b.user_id = t.seller_user_id)
                )
                ORDER BY t.executed_at DESC, t.id DESC
                LIMIT ?
                """;
        List<BigDecimal> prices = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, Math.min(Math.max(limit, 1), 100));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    BigDecimal price = rs.getBigDecimal("execution_price");
                    if (price != null && price.compareTo(BigDecimal.ZERO) > 0) prices.add(price);
                }
            }
        }
        return prices;
    }

    /**
     * Returns recent executed market prices from every participant, including
     * bot-to-bot executions. Every matched trade is part of the exchange tape
     * and therefore participates in price discovery.
     */
    public List<BigDecimal> findRecentTradePrices(Connection connection, int limit) throws SQLException {
        String sql = """
                SELECT execution_price
                FROM trades
                ORDER BY executed_at DESC, id DESC
                LIMIT ?
                """;
        List<BigDecimal> prices = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, Math.min(Math.max(limit, 1), 100));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    BigDecimal price = rs.getBigDecimal("execution_price");
                    if (price != null && price.compareTo(BigDecimal.ZERO) > 0) {
                        prices.add(price);
                    }
                }
            }
        }
        return prices;
    }

    /** Latest execution involving a non-bot account, if one exists. */
    public Optional<BigDecimal> findLatestExternalTradePrice(Connection connection) throws SQLException {
        List<BigDecimal> prices = findRecentExternalTradePrices(connection, 1);
        return prices.isEmpty() ? Optional.empty() : Optional.of(prices.get(0));
    }

    /** Legacy name retained for source compatibility; now excludes bot-only trades. */
    public Optional<BigDecimal> findLatestTradePrice(Connection connection) throws SQLException {
        return findLatestExternalTradePrice(connection);
    }

    public Optional<BotAccount> findById(Connection connection, long botId) throws SQLException {
        String sql = """
                SELECT b.id, b.user_id, u.username, b.strategy, b.enabled,
                       b.max_order_value, b.max_exposure
                FROM bot_accounts b
                JOIN users u ON b.user_id = u.id
                WHERE b.id = ?
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, botId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new BotAccount(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getString("username"),
                        rs.getString("strategy"),
                        rs.getBoolean("enabled"),
                        rs.getBigDecimal("max_order_value"),
                        rs.getBigDecimal("max_exposure")
                ));
            }
        }
    }

    public void setBotEnabled(Connection connection, long botId, boolean enabled) throws SQLException {
        String sql = "UPDATE bot_accounts SET enabled = ? WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setBoolean(1, enabled);
            statement.setLong(2, botId);
            statement.executeUpdate();
        }
    }

    public void recordActivity(
            Connection connection,
            long botAccountId,
            Long orderId,
            String decisionMetadataJson
    ) throws SQLException {

        String sql = """
                INSERT INTO bot_activity (bot_account_id, order_id, decision_metadata)
                VALUES (?, ?, ?)
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, botAccountId);
            if (orderId != null) {
                statement.setLong(2, orderId);
            } else {
                statement.setNull(2, Types.BIGINT);
            }
            statement.setString(3, decisionMetadataJson != null ? decisionMetadataJson : "{}");
            statement.executeUpdate();
        }
    }

    public List<BotActivity> findRecentActivity(Connection connection, int limit) throws SQLException {
        String sql = """
                SELECT a.id, a.bot_account_id, b.strategy, a.order_id,
                       a.decision_metadata, a.created_at
                FROM bot_activity a
                JOIN bot_accounts b ON a.bot_account_id = b.id
                ORDER BY a.created_at DESC, a.id DESC
                LIMIT ?
                """;

        List<BotActivity> activities = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, Math.min(Math.max(limit, 1), 100));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    long orderIdVal = rs.getLong("order_id");
                    Long orderId = rs.wasNull() ? null : orderIdVal;
                    activities.add(new BotActivity(
                            rs.getLong("id"),
                            rs.getLong("bot_account_id"),
                            rs.getString("strategy"),
                            orderId,
                            rs.getString("decision_metadata"),
                            rs.getTimestamp("created_at").toInstant()
                    ));
                }
            }
        }
        return activities;
    }
}
