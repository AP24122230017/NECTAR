package com.nectar.security;

import com.nectar.persistence.DatabaseManager;
import com.nectar.testutil.TestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "NECTAR_TEST_DB_URL", matches = ".+")
class AuditLogServiceTest {

    private static DatabaseManager databaseManager;
    private static AuditLogService auditLogService;

    @BeforeAll
    static void setUp() {
        databaseManager = TestDatabase.createManager();
        auditLogService = new AuditLogService(databaseManager);
    }

    @AfterAll
    static void tearDown() {
        if (databaseManager != null) {
            databaseManager.close();
        }
    }

    @Test
    void shouldRecordAuditEventsAndVerifyChain() throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            auditLogService.recordEvent(
                    conn,
                    "TEST_EVENT_START",
                    null,
                    "{\"testId\":\"" + UUID.randomUUID()
                            + "\",\"amount\":123.45000000,\"details\":{\"z\":1,\"a\":true}}"
            );
            auditLogService.recordEvent(
                    conn,
                    "TEST_EVENT_ACTION",
                    null,
                    "{\"action\":\"TRADE_SETTLEMENT\"}"
            );
        }

        AuditLogService.AuditVerificationResult result = auditLogService.verifyChain();
        assertTrue(result.isValid(), "Chain must be valid for correctly recorded events: " + result.message());
        assertTrue(result.verifiedRecordsCount() >= 2);
    }

    @Test
    void shouldDetectTamperedHashCalculation() {
        // Direct calculation test: altering canonical data produces different hash
        String hash1 = AuditLogService.calculateHash(1, "TRANSFER", 5L, "{\"amount\":100}", AuditLogService.GENESIS_HASH);
        String hash2 = AuditLogService.calculateHash(1, "TRANSFER", 5L, "{\"amount\":999}", AuditLogService.GENESIS_HASH);
        assertNotEquals(hash1, hash2, "Altered payload must produce completely different SHA-256 hash");

        String hash3 = AuditLogService.calculateHash(2, "TRANSFER", 5L, "{\"amount\":100}", hash1);
        String hash4 = AuditLogService.calculateHash(2, "TRANSFER", 5L, "{\"amount\":100}", "tampered_prev_hash");
        assertNotEquals(hash3, hash4, "Altered previous hash must break hash link");
    }
}
