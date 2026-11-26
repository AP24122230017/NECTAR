
package com.nectar.config;

public final class DatabaseConfig {

    private final String jdbcUrl;
    private final String username;
    private final String password;

    private final int maximumPoolSize;
    private final int minimumIdle;
    private final int connectionTimeout;

    public DatabaseConfig() {
        this(
                getEnvironmentValue("NECTAR_DB_URL", "jdbc:mysql://localhost:3306/nectar_db"),
                getEnvironmentValue("NECTAR_DB_USERNAME", "nectar_app"),
                getEnvironmentValue("NECTAR_DB_PASSWORD", "")
        );
    }

    private DatabaseConfig(String jdbcUrl, String username, String password) {
        this.jdbcUrl = jdbcUrl;
        this.username = username;
        this.password = password;

        this.maximumPoolSize = Integer.parseInt(
                getEnvironmentValue(
                        "NECTAR_DB_POOL_MAX",
                        "10"
                )
        );

        this.minimumIdle = Integer.parseInt(
                getEnvironmentValue(
                        "NECTAR_DB_POOL_MIN_IDLE",
                        "2"
                )
        );

        this.connectionTimeout = Integer.parseInt(
                getEnvironmentValue(
                        "NECTAR_DB_CONNECTION_TIMEOUT",
                        "30000"
                )
        );

        validate();
    }

    public static DatabaseConfig forTest() {
        String testUrl = getEnvironmentValue("NECTAR_TEST_DB_URL", "");
        String testUsername = getEnvironmentValue("NECTAR_TEST_DB_USERNAME", "");
        String testPassword = getEnvironmentValue("NECTAR_TEST_DB_PASSWORD", "");

        if (testUrl.isBlank() || testUsername.isBlank() || testPassword.isBlank()) {
            throw new IllegalStateException(
                    "Dedicated test database configuration is required: set NECTAR_TEST_DB_URL, "
                            + "NECTAR_TEST_DB_USERNAME and NECTAR_TEST_DB_PASSWORD.");
        }

        String databaseName = testUrl.split("\\?", 2)[0];
        databaseName = databaseName.substring(databaseName.lastIndexOf('/') + 1);
        String applicationUrl = getEnvironmentValue("NECTAR_DB_URL", "jdbc:mysql://localhost:3306/nectar_db");
        if ("nectar_db".equalsIgnoreCase(databaseName)
                || testUrl.equalsIgnoreCase(applicationUrl)) {
            throw new IllegalArgumentException(
                    "The test database must be separate from the application database.");
        }

        return new DatabaseConfig(testUrl, testUsername, testPassword);
    }

    private static String getEnvironmentValue(
            String key,
            String defaultValue
    ) {

        String value = System.getenv(key);

        if (value == null || value.isBlank()) {
            return defaultValue;
        }

        return value.trim();
    }

    private void validate() {

        if (jdbcUrl.isBlank()) {
            throw new IllegalArgumentException(
                    "Database JDBC URL cannot be empty"
            );
        }

        if (username.isBlank()) {
            throw new IllegalArgumentException(
                    "Database username cannot be empty"
            );
        }

        if (password.isBlank()) {
            throw new IllegalArgumentException(
                    "Database password is missing. Set NECTAR_DB_PASSWORD."
            );
        }

        if (maximumPoolSize < 1) {
            throw new IllegalArgumentException(
                    "Maximum pool size must be at least 1"
            );
        }

        if (minimumIdle < 0 ||
                minimumIdle > maximumPoolSize) {

            throw new IllegalArgumentException(
                    "Minimum idle connections must be between 0 and maximum pool size"
            );
        }

        if (connectionTimeout < 250) {
            throw new IllegalArgumentException(
                    "Connection timeout must be at least 250 milliseconds"
            );
        }
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public int getMaximumPoolSize() {
        return maximumPoolSize;
    }

    public int getMinimumIdle() {
        return minimumIdle;
    }

    public int getConnectionTimeout() {
        return connectionTimeout;
    }
}
