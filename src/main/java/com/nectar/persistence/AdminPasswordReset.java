package com.nectar.persistence;

import com.nectar.config.DatabaseConfig;
import com.nectar.security.PasswordService;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Arrays;

public final class AdminPasswordReset {

    public static void main(String[] args) throws Exception {

        DatabaseConfig config = new DatabaseConfig();

        String databaseUrl = config.getJdbcUrl().split("\\?", 2)[0];

        if (!databaseUrl.endsWith("/nectar_dev_db")) {
            throw new IllegalStateException(
                "Safety check failed: database is not nectar_dev_db."
            );
        }

        String configuredPassword =
            System.getenv("NECTAR_ADMIN_PASSWORD");

        if (configuredPassword == null
                || configuredPassword.length() < 12
                || configuredPassword.length() > 128) {
            throw new IllegalArgumentException(
                "Admin password must contain 12 to 128 characters."
            );
        }

        char[] password = configuredPassword.toCharArray();

        try (DatabaseManager manager = new DatabaseManager(config)) {

            PasswordService passwordService = new PasswordService();
            String passwordHash = passwordService.hashPassword(password);

            try (Connection connection = manager.getConnection()) {

                connection.setAutoCommit(false);

                try {
                    long adminId;

                    try (PreparedStatement statement =
                            connection.prepareStatement(
                                "SELECT id FROM users " +
                                "WHERE username = ? AND role = 'ADMIN'"
                            )) {

                        statement.setString(1, "admin");

                        try (ResultSet result = statement.executeQuery()) {
                            if (!result.next()) {
                                throw new IllegalStateException(
                                    "Admin account not found."
                                );
                            }

                            adminId = result.getLong("id");

                            if (result.next()) {
                                throw new IllegalStateException(
                                    "Multiple admin accounts found."
                                );
                            }
                        }
                    }

                    try (PreparedStatement statement =
                            connection.prepareStatement(
                                "UPDATE user_credentials " +
                                "SET password_hash = ?, hash_version = ? " +
                                "WHERE user_id = ?"
                            )) {

                        statement.setString(1, passwordHash);
                        statement.setString(2, "argon2id-v1");
                        statement.setLong(3, adminId);

                        int updated = statement.executeUpdate();

                        if (updated != 1) {
                            throw new IllegalStateException(
                                "Expected one credential update; got " + updated
                            );
                        }
                    }

                    connection.commit();
                    System.out.println(
                        "SUCCESS: Admin password updated in nectar_dev_db."
                    );

                } catch (Exception exception) {
                    connection.rollback();
                    throw exception;
                } finally {
                    connection.setAutoCommit(true);
                }
            }

        } finally {
            Arrays.fill(password, '\0');
        }
    }
}
