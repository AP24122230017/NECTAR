package com.nectar.repositories;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class TransferRepository {

    public record P2pTransfer(
            long id,
            long senderUserId,
            long recipientUserId,
            String senderUsername,
            String recipientUsername,
            String assetCode,
            BigDecimal amount,
            String nonce,
            String signature,
            String status,
            String idempotencyKey,
            Instant createdAt,
            Instant expiresAt
    ) {}

    public long createTransfer(
            Connection connection,
            long senderUserId,
            long recipientUserId,
            String assetCode,
            BigDecimal amount,
            String nonce,
            String signature,
            String status,
            String idempotencyKey,
            Instant expiresAt
    ) throws SQLException {

        String sql = """
                INSERT INTO p2p_transfers (
                    sender_user_id, recipient_user_id, asset_code, amount,
                    nonce, signature, status, idempotency_key, expires_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, senderUserId);
            statement.setLong(2, recipientUserId);
            statement.setString(3, assetCode != null ? assetCode : "CHIX");
            statement.setBigDecimal(4, amount);
            statement.setString(5, nonce);
            statement.setString(6, signature);
            statement.setString(7, status);
            statement.setString(8, idempotencyKey);
            statement.setTimestamp(9, Timestamp.from(expiresAt));
            statement.executeUpdate();

            try (ResultSet rs = statement.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
                throw new SQLException("Failed to get generated transfer ID");
            }
        }
    }

    public List<P2pTransfer> findTransfersByUserId(Connection connection, long userId, int limit) throws SQLException {
        String sql = """
                SELECT t.id, t.sender_user_id, t.recipient_user_id,
                       u1.username AS sender_username, u2.username AS recipient_username,
                       t.asset_code, t.amount, t.nonce, t.signature,
                       t.status, t.idempotency_key, t.created_at, t.expires_at
                FROM p2p_transfers t
                JOIN users u1 ON t.sender_user_id = u1.id
                JOIN users u2 ON t.recipient_user_id = u2.id
                WHERE t.sender_user_id = ? OR t.recipient_user_id = ?
                ORDER BY t.created_at DESC, t.id DESC
                LIMIT ?
                """;

        List<P2pTransfer> transfers = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, userId);
            statement.setInt(3, Math.min(Math.max(limit, 1), 100));

            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    transfers.add(new P2pTransfer(
                            rs.getLong("id"),
                            rs.getLong("sender_user_id"),
                            rs.getLong("recipient_user_id"),
                            rs.getString("sender_username"),
                            rs.getString("recipient_username"),
                            rs.getString("asset_code"),
                            rs.getBigDecimal("amount"),
                            rs.getString("nonce"),
                            rs.getString("signature"),
                            rs.getString("status"),
                            rs.getString("idempotency_key"),
                            rs.getTimestamp("created_at").toInstant(),
                            rs.getTimestamp("expires_at").toInstant()
                    ));
                }
            }
        }
        return transfers;
    }

    public Optional<P2pTransfer> findByIdempotency(Connection connection, long senderUserId, String idempotencyKey) throws SQLException {
        String sql = """
                SELECT t.id, t.sender_user_id, t.recipient_user_id,
                       u1.username AS sender_username, u2.username AS recipient_username,
                       t.asset_code, t.amount, t.nonce, t.signature,
                       t.status, t.idempotency_key, t.created_at, t.expires_at
                FROM p2p_transfers t
                JOIN users u1 ON t.sender_user_id = u1.id
                JOIN users u2 ON t.recipient_user_id = u2.id
                WHERE t.sender_user_id = ? AND t.idempotency_key = ?
                LIMIT 1
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, senderUserId);
            statement.setString(2, idempotencyKey);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new P2pTransfer(
                        rs.getLong("id"),
                        rs.getLong("sender_user_id"),
                        rs.getLong("recipient_user_id"),
                        rs.getString("sender_username"),
                        rs.getString("recipient_username"),
                        rs.getString("asset_code"),
                        rs.getBigDecimal("amount"),
                        rs.getString("nonce"),
                        rs.getString("signature"),
                        rs.getString("status"),
                        rs.getString("idempotency_key"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("expires_at").toInstant()
                ));
            }
        }
    }
}
