
package com.nectar.persistence;

import com.nectar.config.DatabaseConfig;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.SQLException;

public final class DatabaseManager implements AutoCloseable {

    private final HikariDataSource dataSource;

    public DatabaseManager(DatabaseConfig databaseConfig) {

        HikariConfig config = new HikariConfig();

        config.setJdbcUrl(databaseConfig.getJdbcUrl());

        config.setUsername(databaseConfig.getUsername());

        config.setPassword(databaseConfig.getPassword());

        config.setDriverClassName(
                "com.mysql.cj.jdbc.Driver"
        );

        config.setMaximumPoolSize(
                databaseConfig.getMaximumPoolSize()
        );

        config.setMinimumIdle(
                databaseConfig.getMinimumIdle()
        );

        config.setConnectionTimeout(
                databaseConfig.getConnectionTimeout()
        );

        config.setPoolName("NECTAR-HikariPool");

        config.setConnectionTestQuery("SELECT 1");

        this.dataSource = new HikariDataSource(config);
    }

    public Connection getConnection() throws SQLException {

        return dataSource.getConnection();
    }

    public boolean isHealthy() {

        try (Connection connection = getConnection()) {

            return connection.isValid(3);

        } catch (SQLException exception) {

            return false;
        }
    }

    @Override
    public void close() {

        if (dataSource != null && !dataSource.isClosed()) {

            dataSource.close();
        }
    }
}
