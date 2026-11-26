package com.nectar.ai;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class AiRepository {

    public record MarketPrediction(
            long id,
            long modelId,
            String symbol,
            String direction,
            BigDecimal confidence,
            int horizonSeconds,
            BigDecimal referencePrice,
            BigDecimal predictedPrice,
            Instant targetTime,
            String status,
            Instant predictedAt
    ) {}

    public record FraudAssessment(
            long id,
            long modelId,
            Long userId,
            String transactionType,
            String transactionReference,
            BigDecimal riskScore,
            String riskLevel,
            String detectedPatterns,
            String status,
            Instant assessedAt
    ) {}

    public long ensureModelRegistered(
            Connection connection,
            String modelName,
            String modelType,
            String version,
            String algorithm
    ) throws SQLException {
        String query = "SELECT id FROM ai_model_registry WHERE model_name = ? AND model_version = ?";
        try (PreparedStatement stmt = connection.prepareStatement(query)) {
            stmt.setString(1, modelName);
            stmt.setString(2, version);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getLong("id");
                }
            }
        }

        String insert = """
                INSERT INTO ai_model_registry (
                    model_name, model_type, model_version, algorithm, status, activated_at
                ) VALUES (?, ?, ?, ?, 'ACTIVE', CURRENT_TIMESTAMP(6))
                """;
        try (PreparedStatement stmt = connection.prepareStatement(insert, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setString(1, modelName);
            stmt.setString(2, modelType);
            stmt.setString(3, version);
            stmt.setString(4, algorithm);
            stmt.executeUpdate();
            try (ResultSet rs = stmt.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
                throw new SQLException("Failed to get generated model ID");
            }
        }
    }

    public long recordPrediction(
            Connection connection,
            long modelId,
            String symbol,
            String direction,
            BigDecimal confidence,
            int horizonSeconds,
            BigDecimal referencePrice,
            BigDecimal predictedPrice,
            Instant targetTime
    ) throws SQLException {
        String sql = """
                INSERT INTO market_predictions (
                    model_id, market_symbol, prediction_direction, confidence,
                    prediction_horizon_seconds, reference_price, predicted_price,
                    target_time, prediction_status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')
                """;

        try (PreparedStatement stmt = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setLong(1, modelId);
            stmt.setString(2, symbol != null ? symbol : "CHIX/INR");
            stmt.setString(3, direction);
            stmt.setBigDecimal(4, confidence);
            stmt.setInt(5, horizonSeconds);
            stmt.setBigDecimal(6, referencePrice);
            stmt.setBigDecimal(7, predictedPrice);
            stmt.setTimestamp(8, Timestamp.from(targetTime));
            stmt.executeUpdate();
            try (ResultSet rs = stmt.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
                throw new SQLException("Failed to get generated prediction ID");
            }
        }
    }

    public long recordFraudAssessment(
            Connection connection,
            long modelId,
            Long userId,
            String txType,
            String txRef,
            BigDecimal riskScore,
            String riskLevel,
            String patternsJson
    ) throws SQLException {
        String sql = """
                INSERT INTO fraud_assessments (
                    model_id, user_id, transaction_type, transaction_reference,
                    risk_score, risk_level, detected_patterns, assessment_status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING_REVIEW')
                """;

        try (PreparedStatement stmt = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setLong(1, modelId);
            if (userId != null) {
                stmt.setLong(2, userId);
            } else {
                stmt.setNull(2, Types.BIGINT);
            }
            stmt.setString(3, txType);
            stmt.setString(4, txRef);
            stmt.setBigDecimal(5, riskScore);
            stmt.setString(6, riskLevel);
            stmt.setString(7, patternsJson != null ? patternsJson : "[]");
            stmt.executeUpdate();
            try (ResultSet rs = stmt.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
                throw new SQLException("Failed to get generated assessment ID");
            }
        }
    }

    public List<MarketPrediction> findRecentPredictions(Connection connection, int limit) throws SQLException {
        String sql = """
                SELECT id, model_id, market_symbol, prediction_direction, confidence,
                       prediction_horizon_seconds, reference_price, predicted_price,
                       target_time, prediction_status, predicted_at
                FROM market_predictions
                ORDER BY predicted_at DESC, id DESC
                LIMIT ?
                """;

        List<MarketPrediction> list = new ArrayList<>();
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setInt(1, Math.min(Math.max(limit, 1), 50));
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    list.add(new MarketPrediction(
                            rs.getLong("id"),
                            rs.getLong("model_id"),
                            rs.getString("market_symbol"),
                            rs.getString("prediction_direction"),
                            rs.getBigDecimal("confidence"),
                            rs.getInt("prediction_horizon_seconds"),
                            rs.getBigDecimal("reference_price"),
                            rs.getBigDecimal("predicted_price"),
                            rs.getTimestamp("target_time").toInstant(),
                            rs.getString("prediction_status"),
                            rs.getTimestamp("predicted_at").toInstant()
                    ));
                }
            }
        }
        return list;
    }

    public List<FraudAssessment> findRecentFraudAssessments(Connection connection, int limit) throws SQLException {
        String sql = """
                SELECT id, model_id, user_id, transaction_type, transaction_reference,
                       risk_score, risk_level, detected_patterns, assessment_status, assessed_at
                FROM fraud_assessments
                ORDER BY assessed_at DESC, id DESC
                LIMIT ?
                """;

        List<FraudAssessment> list = new ArrayList<>();
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setInt(1, Math.min(Math.max(limit, 1), 50));
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    long userIdVal = rs.getLong("user_id");
                    Long userId = rs.wasNull() ? null : userIdVal;
                    list.add(new FraudAssessment(
                            rs.getLong("id"),
                            rs.getLong("model_id"),
                            userId,
                            rs.getString("transaction_type"),
                            rs.getString("transaction_reference"),
                            rs.getBigDecimal("risk_score"),
                            rs.getString("risk_level"),
                            rs.getString("detected_patterns"),
                            rs.getString("assessment_status"),
                            rs.getTimestamp("assessed_at").toInstant()
                    ));
                }
            }
        }
        return list;
    }
}
