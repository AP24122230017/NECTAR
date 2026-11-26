package com.nectar.trading;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class OrderRepository {

    public record Ticker(
            BigDecimal lastPrice,
            BigDecimal high24h,
            BigDecimal low24h,
            BigDecimal volume24h,
            long tradeCount24h
    ) {}

    public synchronized long getNextSequenceNumber(Connection connection) throws SQLException {
        String sql = "SELECT COALESCE(MAX(sequence_number), 0) + 1 FROM orders";
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            if (rs.next()) {
                return rs.getLong(1);
            }
            return 1;
        }
    }

    public long createOrder(
            Connection connection,
            long userId,
            Order.Side side,
            Order.OrderType type,
            BigDecimal limitPrice,
            BigDecimal originalQuantity,
            BigDecimal remainingQuantity,
            Order.OrderStatus status,
            long sequenceNumber
    ) throws SQLException {

        String sql = """
                INSERT INTO orders (
                    user_id, side, order_type, limit_price,
                    original_quantity, remaining_quantity, status, sequence_number
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, userId);
            statement.setString(2, side.name());
            statement.setString(3, type.name());
            if (limitPrice != null) {
                statement.setBigDecimal(4, limitPrice);
            } else {
                statement.setNull(4, Types.DECIMAL);
            }
            statement.setBigDecimal(5, originalQuantity);
            statement.setBigDecimal(6, remainingQuantity);
            statement.setString(7, status.name());
            statement.setLong(8, sequenceNumber);
            statement.executeUpdate();

            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
                throw new SQLException("Failed to get generated order ID");
            }
        }
    }

    public void updateOrderRemainingAndStatus(
            Connection connection,
            long orderId,
            BigDecimal remainingQuantity,
            Order.OrderStatus status
    ) throws SQLException {

        String sql = """
                UPDATE orders
                SET remaining_quantity = ?, status = ?
                WHERE id = ?
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setBigDecimal(1, remainingQuantity);
            statement.setString(2, status.name());
            statement.setLong(3, orderId);
            statement.executeUpdate();
        }
    }

    public long createTrade(
            Connection connection,
            long buyOrderId,
            long sellOrderId,
            long buyerUserId,
            long sellerUserId,
            BigDecimal executionPrice,
            BigDecimal quantity
    ) throws SQLException {

        String sql = """
                INSERT INTO trades (
                    buy_order_id, sell_order_id, buyer_user_id,
                    seller_user_id, execution_price, quantity
                ) VALUES (?, ?, ?, ?, ?, ?)
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, buyOrderId);
            statement.setLong(2, sellOrderId);
            statement.setLong(3, buyerUserId);
            statement.setLong(4, sellerUserId);
            statement.setBigDecimal(5, executionPrice);
            statement.setBigDecimal(6, quantity);
            statement.executeUpdate();

            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
                throw new SQLException("Failed to get generated trade ID");
            }
        }
    }

    public Optional<Order> findOrderById(Connection connection, long orderId) throws SQLException {
        String sql = """
                SELECT id, user_id, side, order_type, limit_price,
                       original_quantity, remaining_quantity, status,
                       sequence_number, created_at
                FROM orders
                WHERE id = ?
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, orderId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapOrder(rs));
            }
        }
    }

    /**
     * Loads and locks one order row for matching/cancellation. The caller must
     * execute this inside an explicit transaction.
     */
    public Optional<Order> findOrderByIdForUpdate(Connection connection, long orderId) throws SQLException {
        String sql = """
                SELECT id, user_id, side, order_type, limit_price,
                       original_quantity, remaining_quantity, status,
                       sequence_number, created_at
                FROM orders
                WHERE id = ?
                FOR UPDATE
                """;

        Order stored;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, orderId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                stored = mapOrder(rs);
            }
        }

        // The trade tape is authoritative for fills. Older matching-engine versions
        // could leave remaining_quantity out of sync with partial executions, which
        // then caused cancellation to release more funds than the wallet had reserved.
        String fillsSql = """
                SELECT COALESCE(SUM(quantity), 0) AS executed_quantity
                FROM trades
                WHERE buy_order_id = ? OR sell_order_id = ?
                """;
        BigDecimal executed = BigDecimal.ZERO;
        try (PreparedStatement statement = connection.prepareStatement(fillsSql)) {
            statement.setLong(1, orderId);
            statement.setLong(2, orderId);
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) executed = rs.getBigDecimal("executed_quantity");
            }
        }

        if (!stored.isOpen()) return Optional.of(stored);

        BigDecimal actualRemaining = stored.originalQuantity().subtract(executed);
        if (actualRemaining.compareTo(BigDecimal.ZERO) < 0) actualRemaining = BigDecimal.ZERO;
        Order.OrderStatus actualStatus;
        if (actualRemaining.compareTo(BigDecimal.ZERO) == 0) {
            actualStatus = Order.OrderStatus.FILLED;
        } else if (executed.compareTo(BigDecimal.ZERO) > 0) {
            actualStatus = Order.OrderStatus.PARTIALLY_FILLED;
        } else {
            actualStatus = Order.OrderStatus.OPEN;
        }

        if (stored.remainingQuantity().compareTo(actualRemaining) != 0
                || stored.status() != actualStatus) {
            updateOrderRemainingAndStatus(connection, orderId, actualRemaining, actualStatus);
        }

        return Optional.of(new Order(
                stored.id(), stored.userId(), stored.side(), stored.type(), stored.limitPrice(),
                stored.originalQuantity(), actualRemaining, actualStatus,
                stored.sequenceNumber(), stored.createdAt()));
    }

    public List<Order> findActiveRestingOrders(Connection connection) throws SQLException {
        String sql = """
                SELECT o.id, o.user_id, o.side, o.order_type, o.limit_price,
                       o.original_quantity,
                       GREATEST(o.original_quantity - COALESCE(f.executed_quantity, 0), 0) AS remaining_quantity,
                       CASE
                           WHEN GREATEST(o.original_quantity - COALESCE(f.executed_quantity, 0), 0) = 0 THEN 'FILLED'
                           WHEN COALESCE(f.executed_quantity, 0) > 0 THEN 'PARTIALLY_FILLED'
                           ELSE 'OPEN'
                       END AS status,
                       o.sequence_number, o.created_at
                FROM orders o
                LEFT JOIN (
                    SELECT order_id, SUM(quantity) AS executed_quantity
                    FROM (
                        SELECT buy_order_id AS order_id, quantity FROM trades
                        UNION ALL
                        SELECT sell_order_id AS order_id, quantity FROM trades
                    ) executions
                    GROUP BY order_id
                ) f ON f.order_id = o.id
                WHERE o.status IN ('OPEN', 'PARTIALLY_FILLED')
                  AND o.order_type = 'LIMIT'
                  AND GREATEST(o.original_quantity - COALESCE(f.executed_quantity, 0), 0) > 0
                ORDER BY o.sequence_number ASC
                """;

        List<Order> orders = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                orders.add(mapOrder(rs));
            }
        }
        return orders;
    }

    /**
     * Returns the total INR that must remain reserved for a user's other open
     * BUY LIMIT orders. Remaining quantities are derived from the trade tape,
     * rather than trusting potentially stale remaining_quantity columns.
     * The incoming order is excluded so MatchingEngine can add its live
     * remaining reservation separately (including MARKET orders).
     */
    public BigDecimal calculateOpenBuyReservationForUser(
            Connection connection, long userId, long excludedOrderId) throws SQLException {
        String sql = """
                SELECT o.limit_price,
                       GREATEST(o.original_quantity - COALESCE(f.executed_quantity, 0), 0) AS actual_remaining
                FROM orders o
                LEFT JOIN (
                    SELECT order_id, SUM(quantity) AS executed_quantity
                    FROM (
                        SELECT buy_order_id AS order_id, quantity FROM trades
                        UNION ALL
                        SELECT sell_order_id AS order_id, quantity FROM trades
                    ) executions
                    GROUP BY order_id
                ) f ON f.order_id = o.id
                WHERE o.user_id = ?
                  AND o.id <> ?
                  AND o.side = 'BUY'
                  AND o.order_type = 'LIMIT'
                  AND o.status IN ('OPEN', 'PARTIALLY_FILLED')
                """;

        BigDecimal total = BigDecimal.ZERO.setScale(8);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, excludedOrderId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    BigDecimal remaining = rs.getBigDecimal("actual_remaining");
                    if (remaining == null || remaining.compareTo(BigDecimal.ZERO) <= 0) continue;
                    BigDecimal price = rs.getBigDecimal("limit_price");
                    if (price == null) continue;
                    BigDecimal orderReservation = price.multiply(remaining)
                            .setScale(8, RoundingMode.CEILING);
                    total = total.add(orderReservation);
                }
            }
        }
        return total.setScale(8, RoundingMode.CEILING);
    }

    public List<Order> findOpenOrdersByUserId(Connection connection, long userId) throws SQLException {
        String sql = """
                SELECT id, user_id, side, order_type, limit_price,
                       original_quantity, remaining_quantity, status,
                       sequence_number, created_at
                FROM orders
                WHERE user_id = ? AND status IN ('OPEN', 'PARTIALLY_FILLED')
                ORDER BY created_at DESC
                """;

        List<Order> orders = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    orders.add(mapOrder(rs));
                }
            }
        }
        return orders;
    }

    public List<Order> findOrdersByUserId(Connection connection, long userId, int limit) throws SQLException {
        String sql = """
                SELECT id, user_id, side, order_type, limit_price,
                       original_quantity, remaining_quantity, status,
                       sequence_number, created_at
                FROM orders
                WHERE user_id = ?
                ORDER BY created_at DESC, id DESC
                LIMIT ?
                """;

        List<Order> orders = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setInt(2, Math.min(Math.max(limit, 1), 200));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    orders.add(mapOrder(rs));
                }
            }
        }
        return orders;
    }

    public List<Trade> findRecentTrades(Connection connection, int limit) throws SQLException {
        String sql = """
                SELECT id, buy_order_id, sell_order_id, buyer_user_id,
                       seller_user_id, execution_price, quantity, executed_at
                FROM trades
                ORDER BY executed_at DESC, id DESC
                LIMIT ?
                """;

        List<Trade> trades = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, Math.min(Math.max(limit, 1), 100));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    trades.add(mapTrade(rs));
                }
            }
        }
        return trades;
    }

    public List<Trade> findTradesByUserId(Connection connection, long userId, int limit) throws SQLException {
        String sql = """
                SELECT id, buy_order_id, sell_order_id, buyer_user_id,
                       seller_user_id, execution_price, quantity, executed_at
                FROM trades
                WHERE buyer_user_id = ? OR seller_user_id = ?
                ORDER BY executed_at DESC, id DESC
                LIMIT ?
                """;

        List<Trade> trades = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            statement.setInt(3, Math.min(Math.max(limit, 1), 100));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    trades.add(mapTrade(rs));
                }
            }
        }
        return trades;
    }

    public Ticker get24hTicker(Connection connection) throws SQLException {
        String sql = """
                SELECT
                    (SELECT execution_price FROM trades ORDER BY executed_at DESC, id DESC LIMIT 1) AS last_price,
                    COALESCE(MAX(execution_price), 0) AS high_24h,
                    COALESCE(MIN(execution_price), 0) AS low_24h,
                    COALESCE(SUM(quantity), 0) AS volume_24h,
                    COUNT(id) AS trade_count_24h
                FROM trades
                WHERE executed_at >= DATE_SUB(CURRENT_TIMESTAMP(6), INTERVAL 24 HOUR)
                """;

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            if (rs.next()) {
                BigDecimal last = rs.getBigDecimal("last_price");
                BigDecimal high = rs.getBigDecimal("high_24h");
                BigDecimal low = rs.getBigDecimal("low_24h");
                BigDecimal vol = rs.getBigDecimal("volume_24h");
                long count = rs.getLong("trade_count_24h");

                return new Ticker(
                        last != null ? last : BigDecimal.ZERO,
                        high.compareTo(BigDecimal.ZERO) > 0 ? high : (last != null ? last : BigDecimal.ZERO),
                        low.compareTo(BigDecimal.ZERO) > 0 ? low : (last != null ? last : BigDecimal.ZERO),
                        vol,
                        count
                );
            }
            return new Ticker(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0);
        }
    }

    private Order mapOrder(ResultSet rs) throws SQLException {
        Timestamp ts = rs.getTimestamp("created_at");
        return new Order(
                rs.getLong("id"),
                rs.getLong("user_id"),
                Order.Side.valueOf(rs.getString("side")),
                Order.OrderType.valueOf(rs.getString("order_type")),
                rs.getBigDecimal("limit_price"),
                rs.getBigDecimal("original_quantity"),
                rs.getBigDecimal("remaining_quantity"),
                Order.OrderStatus.valueOf(rs.getString("status")),
                rs.getLong("sequence_number"),
                ts.toInstant()
        );
    }

    private Trade mapTrade(ResultSet rs) throws SQLException {
        Timestamp ts = rs.getTimestamp("executed_at");
        return new Trade(
                rs.getLong("id"),
                rs.getLong("buy_order_id"),
                rs.getLong("sell_order_id"),
                rs.getLong("buyer_user_id"),
                rs.getLong("seller_user_id"),
                rs.getBigDecimal("execution_price"),
                rs.getBigDecimal("quantity"),
                ts.toInstant()
        );
    }
}
