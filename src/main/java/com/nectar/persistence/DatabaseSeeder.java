package com.nectar.persistence;

import com.nectar.repositories.UserRepository;
import com.nectar.repositories.WalletRepository;
import com.nectar.security.PasswordService;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Optional;
import java.util.logging.Logger;

public final class DatabaseSeeder {

    private static final Logger LOGGER = Logger.getLogger(DatabaseSeeder.class.getName());

    public static void seedAdminIfMissing(DatabaseManager databaseManager) {
        String username = System.getenv("NECTAR_ADMIN_USERNAME");
        String email = System.getenv("NECTAR_ADMIN_EMAIL");
        String configuredPassword = System.getenv("NECTAR_ADMIN_PASSWORD");
        if (username == null || username.isBlank()
                || email == null || email.isBlank()
                || configuredPassword == null || configuredPassword.isBlank()) {
            LOGGER.warning(
                    "Admin bootstrap skipped; configure NECTAR_ADMIN_USERNAME, NECTAR_ADMIN_EMAIL and NECTAR_ADMIN_PASSWORD.");
            return;
        }

        if (!username.matches("[A-Za-z0-9_]{3,50}")
                || email.length() > 255
                || !email.matches("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
                || configuredPassword.length() < 12) {
            throw new IllegalArgumentException("Invalid admin bootstrap configuration");
        }

        UserRepository userRepository = new UserRepository();
        WalletRepository walletRepository = new WalletRepository();
        PasswordService passwordService = new PasswordService();
        char[] password = configuredPassword.toCharArray();

        try (Connection conn = databaseManager.getConnection()) {
            Optional<UserRepository.User> adminOpt = userRepository.findByUsernameOrEmail(conn, username);
            if (adminOpt.isEmpty()) {
                LOGGER.info("Seeding configured administrator account.");
                String passHash = passwordService.hashPassword(password);

                conn.setAutoCommit(false);
                try {
                    long adminId = userRepository.createUser(conn, username, email, passHash);

                    try (PreparedStatement stmt = conn.prepareStatement(
                            "UPDATE users SET role = 'ADMIN' WHERE id = ?")) {
                        stmt.setLong(1, adminId);
                        stmt.executeUpdate();
                    }

                    walletRepository.createInitialWallet(conn, adminId);
                    conn.commit();
                    LOGGER.info("Configured administrator account created successfully.");
                } catch (SQLException | RuntimeException e) {
                    conn.rollback();
                    throw e;
                } finally {
                    conn.setAutoCommit(true);
                }
            }
        } catch (SQLException e) {
            LOGGER.warning("Could not seed administrator account: " + e.getMessage());
        } finally {
            Arrays.fill(password, '\0');
        }
    }
}
