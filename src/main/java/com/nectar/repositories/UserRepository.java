
package com.nectar.repositories;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

public final class UserRepository {

    public record User(
            long id,
            String username,
            String email,
            String role,
            String status
    ) {}

    public record Credential(
            long userId,
            String passwordHash,
            String hashVersion
    ) {}

    public long createUser(
            Connection connection,
            String username,
            String email,
            String passwordHash
    ) throws SQLException {

        String userSql = """
                INSERT INTO users (username, email, role, status)
                VALUES (?, ?, 'STUDENT', 'ACTIVE')
                """;

        long userId;

        try (PreparedStatement statement = connection.prepareStatement(
                userSql, Statement.RETURN_GENERATED_KEYS)) {

            statement.setString(1, username);
            statement.setString(2, email);

            statement.executeUpdate();

            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("User ID was not generated");
                }

                userId = keys.getLong(1);
            }
        }

        String credentialSql = """
                INSERT INTO user_credentials
                    (user_id, password_hash, hash_version)
                VALUES (?, ?, ?)
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(credentialSql)) {

            statement.setLong(1, userId);
            statement.setString(2, passwordHash);
            statement.setString(3, "argon2id-v1");

            statement.executeUpdate();
        }

        return userId;
    }

    public Optional<User> findByUsernameOrEmail(
            Connection connection,
            String identifier
    ) throws SQLException {

        String sql = """
                SELECT id, username, email, role, status
                FROM users
                WHERE username = ? OR email = ?
                LIMIT 1
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, identifier);
            statement.setString(2, identifier);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return Optional.empty();
                }

                return Optional.of(new User(
                        result.getLong("id"),
                        result.getString("username"),
                        result.getString("email"),
                        result.getString("role"),
                        result.getString("status")
                ));
            }
        }
    }

    public Optional<Credential> findCredential(
            Connection connection,
            long userId
    ) throws SQLException {

        String sql = """
                SELECT user_id, password_hash, hash_version
                FROM user_credentials
                WHERE user_id = ?
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, userId);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return Optional.empty();
                }

                return Optional.of(new Credential(
                        result.getLong("user_id"),
                        result.getString("password_hash"),
                        result.getString("hash_version")
                ));
            }
        }
    }

    public Optional<User> findById(
            Connection connection,
            long userId
    ) throws SQLException {

        String sql = """
                SELECT id, username, email, role, status
                FROM users
                WHERE id = ?
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, userId);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return Optional.empty();
                }

                return Optional.of(new User(
                        result.getLong("id"),
                        result.getString("username"),
                        result.getString("email"),
                        result.getString("role"),
                        result.getString("status")
                ));
            }
        }
    }
}
