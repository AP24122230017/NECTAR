package com.nectar.testutil;

import com.nectar.config.DatabaseConfig;
import com.nectar.persistence.DatabaseManager;
import org.junit.jupiter.api.Assumptions;

public final class TestDatabase {

    private TestDatabase() {}

    public static DatabaseManager createManager() {
        Assumptions.assumeTrue(
                isConfigured(),
                "Integration tests need a separate database configured with NECTAR_TEST_DB_* variables.");
        return new DatabaseManager(DatabaseConfig.forTest());
    }

    private static boolean isConfigured() {
        return isSet("NECTAR_TEST_DB_URL")
                && isSet("NECTAR_TEST_DB_USERNAME")
                && isSet("NECTAR_TEST_DB_PASSWORD");
    }

    private static boolean isSet(String name) {
        String value = System.getenv(name);
        return value != null && !value.isBlank();
    }
}
