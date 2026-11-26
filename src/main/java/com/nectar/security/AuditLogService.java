package com.nectar.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nectar.persistence.DatabaseManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;

/**
 * SHA-256 hash-chain implementation for tamper-evident audit logging.
 */
public final class AuditLogService {

    public static final String GENESIS_HASH = "0000000000000000000000000000000000000000000000000000000000000000";

    private final DatabaseManager databaseManager;
    private static final ObjectMapper OBJECT_MAPPER = com.nectar.config.JsonConfig.getObjectMapper();
    private static final Object APPEND_LOCK = new Object();

    public record AuditVerificationResult(
            boolean isValid,
            long verifiedRecordsCount,
            Long firstBrokenSequence,
            String message
    ) {}

	public record AuditLogEntry(
        long id,
        long sequenceNumber,
        String eventType,
        Long actorUserId,
        String actorUsername,
        String eventData,
        String previousHash,
        String currentHash,
        String createdAt
) {}

    public AuditLogService(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    public static String canonicalizeJson(String json) {
        if (json == null || json.isBlank()) {
            return "{}";
        }
        try {
            JsonNode tree = OBJECT_MAPPER.readTree(json);
            JsonNode sorted = sortJsonNode(tree);
            return OBJECT_MAPPER.writeValueAsString(sorted);
        } catch (Exception e) {
            throw new IllegalArgumentException("Audit event data must be valid JSON", e);
        }
    }

    private static JsonNode sortJsonNode(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isObject()) {
            ObjectNode objectNode = (ObjectNode) node;
            List<String> fieldNames = new ArrayList<>();
            objectNode.fieldNames().forEachRemaining(fieldNames::add);
            Collections.sort(fieldNames);

            ObjectNode sortedNode = OBJECT_MAPPER.createObjectNode();
            for (String fieldName : fieldNames) {
                sortedNode.set(fieldName, sortJsonNode(objectNode.get(fieldName)));
            }
            return sortedNode;
        } else if (node.isArray()) {
            ArrayNode arrayNode = (ArrayNode) node;
            ArrayNode sortedArray = OBJECT_MAPPER.createArrayNode();
            for (JsonNode item : arrayNode) {
                sortedArray.add(sortJsonNode(item));
            }
            return sortedArray;
        }
        return node;
    }

    public void recordEvent(
            Connection connection,
            String eventType,
            Long actorUserId,
            String canonicalEventJson
    ) throws SQLException {
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("Audit event type is required");
        }

        boolean manageTransaction = connection.getAutoCommit();
        if (manageTransaction) {
            connection.setAutoCommit(false);
        }

        try {
            synchronized (APPEND_LOCK) {
                String normalizedJson = normalizeJsonForStorage(
                        connection,
                        canonicalizeJson(canonicalEventJson)
                );

                String latestSql = """
                        SELECT sequence_number, current_hash
                        FROM audit_logs
                        ORDER BY sequence_number DESC
                        LIMIT 1
                        FOR UPDATE
                        """;

                long nextSequence = 1;
                String previousHash = GENESIS_HASH;

                try (PreparedStatement statement = connection.prepareStatement(latestSql);
                     ResultSet resultSet = statement.executeQuery()) {
                    if (resultSet.next()) {
                        nextSequence = resultSet.getLong("sequence_number") + 1;
                        previousHash = resultSet.getString("current_hash");
                    }
                }

                String currentHash = calculateHash(
                        nextSequence,
                        eventType,
                        actorUserId,
                        canonicalizeJson(normalizedJson),
                        previousHash
                );

                String insertSql = """
                        INSERT INTO audit_logs (
                            sequence_number, event_type, actor_user_id,
                            canonical_event_data, previous_hash, current_hash
                        ) VALUES (?, ?, ?, ?, ?, ?)
                        """;

                try (PreparedStatement statement = connection.prepareStatement(insertSql)) {
                    statement.setLong(1, nextSequence);
                    statement.setString(2, eventType);
                    if (actorUserId != null) {
                        statement.setLong(3, actorUserId);
                    } else {
                        statement.setNull(3, Types.BIGINT);
                    }
                    statement.setString(4, normalizedJson);
                    statement.setString(5, previousHash);
                    statement.setString(6, currentHash);
                    statement.executeUpdate();
                }
            }

            if (manageTransaction) {
                connection.commit();
            }
        } catch (SQLException | RuntimeException e) {
            if (manageTransaction) {
                connection.rollback();
            }
            throw e;
        } finally {
            if (manageTransaction) {
                connection.setAutoCommit(true);
            }
        }
    }

    private String normalizeJsonForStorage(Connection connection, String json) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT CAST(? AS JSON)")) {
            statement.setString(1, json);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new SQLException("MySQL did not return normalized audit event JSON");
                }
                String normalized = resultSet.getString(1);
                if (normalized == null) {
                    throw new SQLException("MySQL returned null for normalized audit event JSON");
                }
                return normalized;
            }
        }
    }

public List<AuditLogEntry> getRecentRecords(int requestedLimit)
        throws SQLException {

    int limit = Math.min(Math.max(requestedLimit, 1), 200);

    String sql = """
            SELECT a.id, a.sequence_number, a.event_type,
                   a.actor_user_id, u.username AS actor_username,
                   a.canonical_event_data, a.previous_hash,
                   a.current_hash, a.created_at
            FROM audit_logs a
            LEFT JOIN users u ON a.actor_user_id = u.id
            ORDER BY a.sequence_number DESC
            LIMIT ?
            """;

    List<AuditLogEntry> records = new ArrayList<>();

    try (Connection connection = databaseManager.getConnection();
         PreparedStatement statement = connection.prepareStatement(sql)) {

        statement.setInt(1, limit);

        try (ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                long actorIdValue = rs.getLong("actor_user_id");
                Long actorUserId = rs.wasNull() ? null : actorIdValue;

                records.add(new AuditLogEntry(
                        rs.getLong("id"),
                        rs.getLong("sequence_number"),
                        rs.getString("event_type"),
                        actorUserId,
                        rs.getString("actor_username"),
                        rs.getString("canonical_event_data"),
                        rs.getString("previous_hash"),
                        rs.getString("current_hash"),
                        rs.getTimestamp("created_at").toInstant().toString()
                ));
            }
        }
    }

    return records;
}

    public AuditVerificationResult verifyChain() throws SQLException {
        try (Connection connection = databaseManager.getConnection()) {
            String sql = """
                    SELECT id, sequence_number, event_type, actor_user_id,
                           canonical_event_data, previous_hash, current_hash
                    FROM audit_logs
                    ORDER BY sequence_number ASC
                    """;

            try (PreparedStatement statement = connection.prepareStatement(sql);
                 ResultSet rs = statement.executeQuery()) {

                long expectedSeq = 1;
                String expectedPrevHash = GENESIS_HASH;
                long count = 0;

                while (rs.next()) {
                    long seq = rs.getLong("sequence_number");
                    String eventType = rs.getString("event_type");
                    long actorIdVal = rs.getLong("actor_user_id");
                    Long actorUserId = rs.wasNull() ? null : actorIdVal;
                    String eventData = rs.getString("canonical_event_data");
                    String prevHash = rs.getString("previous_hash");
                    String currHash = rs.getString("current_hash");

                    // Check sequence continuity
                    if (seq != expectedSeq) {
                        return new AuditVerificationResult(
                                false, count, seq,
                                "Sequence gap or mismatch detected at sequence: " + seq + " (expected " + expectedSeq + ")"
                        );
                    }

                    // Check previous hash link
                    if (!expectedPrevHash.equals(prevHash)) {
                        return new AuditVerificationResult(
                                false, count, seq,
                                "Broken hash link at sequence: " + seq + ". Previous hash does not match prior record."
                        );
                    }

                    // Check current hash integrity
                    String computedHash = calculateHash(seq, eventType, actorUserId, canonicalizeJson(eventData), prevHash);
                    if (!computedHash.equalsIgnoreCase(currHash)) {
                        return new AuditVerificationResult(
                                false, count, seq,
                                "Hash mismatch at sequence: " + seq + ". Canonical event data or hash has been tampered."
                        );
                    }

                    expectedPrevHash = currHash;
                    expectedSeq++;
                    count++;
                }

                return new AuditVerificationResult(
                        true, count, null,
                        "Audit chain is valid and verified. Total verified records: " + count
                );
            }
        }
    }

    public static String calculateHash(
            long sequenceNumber,
            String eventType,
            Long actorUserId,
            String canonicalEventJson,
            String previousHash
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String canonical = String.format("%d|%s|%s|%s|%s",
                    sequenceNumber,
                    eventType,
                    actorUserId != null ? actorUserId.toString() : "SYSTEM",
                    canonicalEventJson != null ? canonicalEventJson : "{}",
                    previousHash != null ? previousHash : GENESIS_HASH
            );
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
