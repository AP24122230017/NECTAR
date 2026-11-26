package com.nectar.repositories;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class WalletRepository {

    public static final BigDecimal INITIAL_INR_GRANT =
            new BigDecimal("50000.00000000");

    public record Wallet(
            long userId,
            BigDecimal availableINR,
            BigDecimal reservedINR,
            BigDecimal availableCHIX,
            BigDecimal reservedCHIX,
            long version
    ) {}

    public record LedgerEntry(
            long id,
            String transactionGroupId,
            String accountType,
            Long userId,
            String assetCode,
            String direction,
            BigDecimal amount,
            String referenceType,
            String referenceId,
            String createdAt
    ) {}

    public record LedgerTotals(
            BigDecimal netINR,
            BigDecimal netCHIX
    ) {}

    public void createInitialWallet(
            Connection connection,
            long userId
    ) throws SQLException {

        String insertWalletSql = """
                INSERT INTO wallets (
                    user_id, available_inr, reserved_inr,
                    available_chix, reserved_chix, version
                ) VALUES (?, ?, 0.00000000, 0.00000000, 0.00000000, 0)
                """;

        try (PreparedStatement walletStmt =
                     connection.prepareStatement(insertWalletSql)) {
            walletStmt.setLong(1, userId);
            walletStmt.setBigDecimal(2, INITIAL_INR_GRANT);
            walletStmt.executeUpdate();
        }

        String transactionGroupId = UUID.randomUUID().toString();

        String insertLedgerSql = """
                INSERT INTO wallet_ledger_entries (
                    transaction_group_id, account_type, user_id,
                    asset_code, direction, amount, reference_type, reference_id
                ) VALUES (?, ?, ?, ?, ?, ?, 'INITIAL_GRANT', ?)
                """;

        try (PreparedStatement ledgerStmt =
                     connection.prepareStatement(insertLedgerSql)) {

            // 1. SYSTEM DEBIT
            ledgerStmt.setString(1, transactionGroupId);
            ledgerStmt.setString(2, "SYSTEM");
            ledgerStmt.setNull(3, Types.BIGINT);
            ledgerStmt.setString(4, "INR");
            ledgerStmt.setString(5, "DEBIT");
            ledgerStmt.setBigDecimal(6, INITIAL_INR_GRANT);
            ledgerStmt.setString(7, String.valueOf(userId));
            ledgerStmt.addBatch();

            // 2. USER CREDIT
            ledgerStmt.setString(1, transactionGroupId);
            ledgerStmt.setString(2, "USER");
            ledgerStmt.setLong(3, userId);
            ledgerStmt.setString(4, "INR");
            ledgerStmt.setString(5, "CREDIT");
            ledgerStmt.setBigDecimal(6, INITIAL_INR_GRANT);
            ledgerStmt.setString(7, String.valueOf(userId));
            ledgerStmt.addBatch();

            ledgerStmt.executeBatch();
        }
    }

    public Optional<Wallet> findByUserId(
            Connection connection,
            long userId
    ) throws SQLException {

        String sql = """
                SELECT user_id, available_inr, reserved_inr,
                       available_chix, reserved_chix, version
                FROM wallets
                WHERE user_id = ?
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, userId);

            try (ResultSet result = statement.executeQuery()) {

                if (!result.next()) {
                    return Optional.empty();
                }

                return Optional.of(new Wallet(
                        result.getLong("user_id"),
                        result.getBigDecimal("available_inr"),
                        result.getBigDecimal("reserved_inr"),
                        result.getBigDecimal("available_chix"),
                        result.getBigDecimal("reserved_chix"),
                        result.getLong("version")
                ));
            }
        }
    }

    public Optional<Wallet> lockWallet(
            Connection connection,
            long userId
    ) throws SQLException {

        String sql = """
                SELECT user_id, available_inr, reserved_inr,
                       available_chix, reserved_chix, version
                FROM wallets
                WHERE user_id = ?
                FOR UPDATE
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, userId);

            try (ResultSet result = statement.executeQuery()) {

                if (!result.next()) {
                    return Optional.empty();
                }

                return Optional.of(new Wallet(
                        result.getLong("user_id"),
                        result.getBigDecimal("available_inr"),
                        result.getBigDecimal("reserved_inr"),
                        result.getBigDecimal("available_chix"),
                        result.getBigDecimal("reserved_chix"),
                        result.getLong("version")
                ));
            }
        }
    }

    public boolean updateBalances(
            Connection connection,
            long userId,
            BigDecimal availableINR,
            BigDecimal reservedINR,
            BigDecimal availableCHIX,
            BigDecimal reservedCHIX,
            long expectedVersion
    ) throws SQLException {

        String sql = """
                UPDATE wallets
                SET available_inr = ?,
                    reserved_inr = ?,
                    available_chix = ?,
                    reserved_chix = ?,
                    version = version + 1
                WHERE user_id = ? AND version = ?
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setBigDecimal(1, availableINR);
            statement.setBigDecimal(2, reservedINR);
            statement.setBigDecimal(3, availableCHIX);
            statement.setBigDecimal(4, reservedCHIX);
            statement.setLong(5, userId);
            statement.setLong(6, expectedVersion);

            return statement.executeUpdate() > 0;
        }
    }

    public void insertLedgerEntry(
            Connection connection,
            String transactionGroupId,
            String accountType,
            Long userId,
            String assetCode,
            String direction,
            BigDecimal amount,
            String referenceType,
            String referenceId
    ) throws SQLException {

        String sql = """
                INSERT INTO wallet_ledger_entries (
                    transaction_group_id, account_type, user_id,
                    asset_code, direction, amount, reference_type, reference_id
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, transactionGroupId);
            statement.setString(2, accountType);
            if (userId != null) {
                statement.setLong(3, userId);
            } else {
                statement.setNull(3, Types.BIGINT);
            }
            statement.setString(4, assetCode);
            statement.setString(5, direction);
            statement.setBigDecimal(6, amount);
            statement.setString(7, referenceType);
            statement.setString(8, referenceId);
            statement.executeUpdate();
        }
    }

    public List<LedgerEntry> findLedgerByUserId(
            Connection connection,
            long userId
    ) throws SQLException {

        String sql = """
                SELECT id, transaction_group_id, account_type,
                       user_id, asset_code, direction, amount,
                       reference_type, reference_id, created_at
                FROM wallet_ledger_entries
                WHERE user_id = ?
                ORDER BY created_at DESC, id DESC
                LIMIT 100
                """;

        List<LedgerEntry> entries = new ArrayList<>();

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, userId);

            try (ResultSet result = statement.executeQuery()) {

                while (result.next()) {

                    long ledgerUserId = result.getLong("user_id");
                    Long nullableUserId = result.wasNull()
                            ? null
                            : ledgerUserId;

                    Timestamp timestamp =
                            result.getTimestamp("created_at");

                    entries.add(new LedgerEntry(
                            result.getLong("id"),
                            result.getString("transaction_group_id"),
                            result.getString("account_type"),
                            nullableUserId,
                            result.getString("asset_code"),
                            result.getString("direction"),
                            result.getBigDecimal("amount"),
                            result.getString("reference_type"),
                            result.getString("reference_id"),
                            timestamp.toInstant().toString()
                    ));
                }
            }
        }

        return entries;
    }

    public LedgerTotals calculateLedgerTotals(
            Connection connection,
            long userId
    ) throws SQLException {

        String sql = """
                SELECT asset_code, direction, SUM(amount) AS total_amount
                FROM wallet_ledger_entries
                WHERE user_id = ?
                GROUP BY asset_code, direction
                """;

        BigDecimal netInr = BigDecimal.ZERO;
        BigDecimal netChix = BigDecimal.ZERO;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);

            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    String asset = rs.getString("asset_code");
                    String direction = rs.getString("direction");
                    BigDecimal total = rs.getBigDecimal("total_amount");

                    if ("INR".equalsIgnoreCase(asset)) {
                        if ("CREDIT".equalsIgnoreCase(direction)) {
                            netInr = netInr.add(total);
                        } else if ("DEBIT".equalsIgnoreCase(direction)) {
                            netInr = netInr.subtract(total);
                        }
                    } else if ("CHIX".equalsIgnoreCase(asset)) {
                        if ("CREDIT".equalsIgnoreCase(direction)) {
                            netChix = netChix.add(total);
                        } else if ("DEBIT".equalsIgnoreCase(direction)) {
                            netChix = netChix.subtract(total);
                        }
                    }
                }
            }
        }

        return new LedgerTotals(netInr, netChix);
    }
}
