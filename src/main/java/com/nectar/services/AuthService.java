
package com.nectar.services;

import com.nectar.crypto.AesGcmService;
import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.SessionRepository;
import com.nectar.repositories.SessionRepository.AdminSession;
import com.nectar.repositories.TotpRepository;
import com.nectar.repositories.UserRepository;
import com.nectar.repositories.WalletRepository;
import com.nectar.security.AuditLogService;
import com.nectar.security.PasswordService;
import com.nectar.security.SecurityEventService;
import com.nectar.security.TotpService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;

public final class AuthService {

    private static final Duration SESSION_DURATION = Duration.ofHours(12);
    private static final Duration PRE_AUTH_DURATION = Duration.ofMinutes(5);

    private final DatabaseManager databaseManager;
    private final UserRepository userRepository;
    private final SessionRepository sessionRepository;
    private final WalletRepository walletRepository;
    private final PasswordService passwordService;
    private final TotpRepository totpRepository;
    private final TotpService totpService;
    private final AesGcmService aesGcmService;
    private final SecurityEventService securityEventService;
    private final AuditLogService auditLogService;
    private final SecureRandom secureRandom = new SecureRandom();

    public record AuthResult(
            String token,
            UserRepository.User user,
            Instant expiresAt
    ) {}

    public record LoginResult(
            boolean requires2FA,
            String preAuthToken,
            AuthResult authResult
    ) {}

    public record TotpSetupData(
            String secret,
            String otpAuthUri
    ) {}

    private record PreAuthSession(
            long userId,
            Instant expiresAt,
            String identifier
    ) {}

    private final Map<String, PreAuthSession> preAuthTokens =
            new ConcurrentHashMap<>();

    private void cleanupExpiredPreAuthTokens() {
        Instant now = Instant.now();

        preAuthTokens.entrySet().removeIf(
                entry -> !now.isBefore(entry.getValue().expiresAt())
        );
    }

    public AuthService(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.userRepository = new UserRepository();
        this.sessionRepository = new SessionRepository();
        this.walletRepository = new WalletRepository();
        this.passwordService = new PasswordService();
        this.totpRepository = new TotpRepository();
        this.totpService = new TotpService();
        this.aesGcmService = new AesGcmService();
        this.securityEventService = new SecurityEventService(databaseManager);
        this.auditLogService = new AuditLogService(databaseManager);
    }

    public SecurityEventService getSecurityEventService() {
        return securityEventService;
    }

    public AuditLogService getAuditLogService() {
        return auditLogService;
    }

    public AuthResult register(
            String username,
            String email,
            char[] password
    ) throws SQLException {

        String normalizedUsername;
        String normalizedEmail;
        String passwordHash;

        try {
            validateRegistration(username, email, password);

            normalizedUsername = username.trim();
            normalizedEmail = email.trim().toLowerCase(Locale.ROOT);

            passwordHash = passwordService.hashPassword(password);

        } finally {
            if (password != null) {
                Arrays.fill(password, '\0');
            }
        }

        try (Connection connection = databaseManager.getConnection()) {
            connection.setAutoCommit(false);

            try {
                long userId = userRepository.createUser(
                        connection,
                        normalizedUsername,
                        normalizedEmail,
                        passwordHash
                );

                walletRepository.createInitialWallet(connection, userId);

                connection.commit();

                UserRepository.User user =
                        userRepository.findById(connection, userId)
                                .orElseThrow(() ->
                                        new SQLException(
                                                "Created user could not be retrieved"
                                        )
                                );

                securityEventService.logSecurityEvent(
                        "USER_REGISTERED",
                        userId,
                        "127.0.0.1",
                        "INFO",
                        UUID.randomUUID().toString(),
                        "{\"username\":\"" + normalizedUsername + "\"}"
                );

                return createSession(user);

            } catch (SQLException | RuntimeException exception) {
                connection.rollback();

                if (exception instanceof SQLException sqlException
                        && sqlException.getSQLState() != null
                        && sqlException.getSQLState().startsWith("23")) {

                    throw new IllegalArgumentException(
                            "Username or email is already registered"
                    );
                }

                throw exception;

            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    public AuthResult login(
            String identifier,
            char[] password
    ) throws SQLException {

        LoginResult result = login(
                identifier,
                password,
                "127.0.0.1"
        );

        if (result.requires2FA()) {
            throw new SecurityException(
                    "Two-factor authentication required"
            );
        }

        return result.authResult();
    }

    public LoginResult login(
            String identifier,
            char[] password,
            String ipAddress
    ) throws SQLException {

        try {
            if (identifier == null
                    || identifier.isBlank()
                    || password == null) {

                throw new IllegalArgumentException(
                        "Username/email and password are required"
                );
            }

            String normalizedIdentifier = identifier.trim();

            cleanupExpiredPreAuthTokens();

            if (securityEventService.isLoginRateLimited(
                    normalizedIdentifier
            )) {

                throw new SecurityException(
                        "Too many failed login attempts. "
                                + "Please wait 15 minutes before retrying."
                );
            }

            try (Connection connection = databaseManager.getConnection()) {

                Optional<UserRepository.User> optionalUser =
                        userRepository.findByUsernameOrEmail(
                                connection,
                                normalizedIdentifier
                        );

                if (optionalUser.isEmpty()) {

                    securityEventService.recordFailedLogin(
                            normalizedIdentifier,
                            ipAddress,
                            null
                    );

                    throw new SecurityException(
                            "Invalid username/email or password"
                    );
                }

                UserRepository.User user = optionalUser.get();

                Optional<UserRepository.Credential> optionalCredential =
                        userRepository.findCredential(
                                connection,
                                user.id()
                        );

                if (optionalCredential.isEmpty()) {

                    securityEventService.recordFailedLogin(
                            normalizedIdentifier,
                            ipAddress,
                            user.id()
                    );

                    throw new SecurityException(
                            "Invalid username/email or password"
                    );
                }

                UserRepository.Credential credential =
                        optionalCredential.get();

                boolean validPassword = passwordService.verifyPassword(
                        password,
                        credential.passwordHash()
                );

                if (!validPassword) {

                    securityEventService.recordFailedLogin(
                            normalizedIdentifier,
                            ipAddress,
                            user.id()
                    );

                    throw new SecurityException(
                            "Invalid username/email or password"
                    );
                }

                if (!"ACTIVE".equals(user.status())) {

                    securityEventService.logSecurityEvent(
                            "SUSPENDED_LOGIN_ATTEMPT",
                            user.id(),
                            ipAddress,
                            "WARNING",
                            UUID.randomUUID().toString(),
                            "{\"status\":\"" + user.status() + "\"}"
                    );

                    throw new SecurityException(
                            "This account is "
                                    + user.status().toLowerCase(Locale.ROOT)
                                    + ". Contact administrator."
                    );
                }

                // Check if 2FA (TOTP) is enabled.
                Optional<TotpRepository.UserTotp> totpOpt =
                        totpRepository.findByUserId(
                                connection,
                                user.id()
                        );

                if (totpOpt.isPresent() && totpOpt.get().enabled()) {

                    byte[] preAuthBytes = new byte[32];
                    secureRandom.nextBytes(preAuthBytes);

                    String preAuthToken = Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(preAuthBytes);

                    preAuthTokens.put(
                            preAuthToken,
                            new PreAuthSession(
                                    user.id(),
                                    Instant.now().plus(PRE_AUTH_DURATION),
                                    normalizedIdentifier
                            )
                    );

                    return new LoginResult(
                            true,
                            preAuthToken,
                            null
                    );
                }

                securityEventService.recordSuccessfulLogin(
                        normalizedIdentifier,
                        ipAddress,
                        user.id()
                );

                AuthResult authResult = createSession(user);

                return new LoginResult(
                        false,
                        null,
                        authResult
                );
            }

        } finally {
            // Always clear the password, including when an exception occurs.
            if (password != null) {
                Arrays.fill(password, '\0');
            }
        }
    }

    public AuthResult verify2Fa(
            String preAuthToken,
            String code,
            String ipAddress
    ) throws SQLException {

        if (preAuthToken == null || preAuthToken.isBlank()
                || code == null || code.isBlank()) {

            throw new IllegalArgumentException(
                    "Pre-auth token and 6-digit 2FA code are required"
            );
        }

        cleanupExpiredPreAuthTokens();

        PreAuthSession preAuth = preAuthTokens.get(preAuthToken);

        if (preAuth == null
                || Instant.now().isAfter(preAuth.expiresAt())) {

            preAuthTokens.remove(preAuthToken);

            throw new SecurityException(
                    "2FA authentication session expired or invalid. "
                            + "Please log in again."
            );
        }

        if (securityEventService.is2FaRateLimited(
                preAuth.userId(),
                ipAddress
        )) {

            throw new SecurityException(
                    "Too many failed verification attempts. "
                            + "Please wait 15 minutes before retrying."
            );
        }

        try (Connection connection = databaseManager.getConnection()) {

            Optional<UserRepository.User> userOpt =
                    userRepository.findById(
                            connection,
                            preAuth.userId()
                    );

            if (userOpt.isEmpty()
                    || !"ACTIVE".equals(userOpt.get().status())) {

                preAuthTokens.remove(preAuthToken);

                throw new SecurityException(
                        "User account not active"
                );
            }

            UserRepository.User user = userOpt.get();

            Optional<TotpRepository.UserTotp> totpOpt =
                    totpRepository.findByUserId(
                            connection,
                            user.id()
                    );

            if (totpOpt.isEmpty() || !totpOpt.get().enabled()) {

                preAuthTokens.remove(preAuthToken);

                throw new SecurityException(
                        "2FA is not enabled for this account"
                );
            }

            TotpRepository.UserTotp totp = totpOpt.get();

            String decryptedSecret = aesGcmService.decryptString(
                    Base64.getEncoder().encodeToString(
                            totp.encryptedSecret()
                    ),
                    "totp:" + user.id()
            );

            long currentEpoch = Instant.now().getEpochSecond();

            java.util.OptionalLong matchedStepOpt =
                    totpService.getMatchingTimeStep(
                            decryptedSecret,
                            code.trim(),
                            currentEpoch
                    );

            if (matchedStepOpt.isEmpty()) {

                securityEventService.record2FaFailure(
                        user.id(),
                        ipAddress,
                        preAuthToken
                );

                throw new SecurityException(
                        "Invalid 2FA verification code"
                );
            }

            long matchedStep = matchedStepOpt.getAsLong();

            // Atomically accept the TOTP time step.
            int updatedRows = totpRepository.compareAndSetTimeStep(
                    connection,
                    user.id(),
                    matchedStep
            );

            if (updatedRows != 1) {

                securityEventService.record2FaFailure(
                        user.id(),
                        ipAddress,
                        preAuthToken
                );

                throw new SecurityException(
                        "2FA code already used. "
                                + "Please wait for the next time step."
                );
            }

            preAuthTokens.remove(preAuthToken);

            securityEventService.clear2FaAttempts(
                    user.id(),
                    ipAddress
            );

            // Clear the counter using the original login identifier.
            securityEventService.recordSuccessfulLogin(
                    preAuth.identifier(),
                    ipAddress,
                    user.id()
            );

            return createSession(user);
        }
    }

    public TotpSetupData setupTotp(long userId) throws SQLException {

        try (Connection connection = databaseManager.getConnection()) {

            connection.setAutoCommit(false);

            try {
                UserRepository.User user =
                        userRepository.findById(connection, userId)
                                .orElseThrow(() ->
                                        new IllegalArgumentException(
                                                "User not found"
                                        )
                                );

                // Acquire an exclusive row lock.
                Optional<TotpRepository.UserTotp> existing =
                        totpRepository.findByUserIdForUpdate(
                                connection,
                                userId
                        );

                if (existing.isPresent() && existing.get().enabled()) {

                    connection.rollback();

                    throw new IllegalStateException(
                            "Two-factor authentication is already enabled. "
                                    + "Disable it first before reconfiguring."
                    );
                }

                // Generate a new unenabled secret.
                String secret = totpService.generateSecret();

                String uri = totpService.getOtpAuthUri(
                        user.username(),
                        secret
                );

                byte[] encryptedSecret = aesGcmService.encrypt(
                        secret.getBytes(StandardCharsets.UTF_8),
                        ("totp:" + userId).getBytes(StandardCharsets.UTF_8)
                );

                totpRepository.upsertSecret(
                        connection,
                        userId,
                        encryptedSecret,
                        false,
                        "aes-256-gcm-v1"
                );

                connection.commit();

                return new TotpSetupData(secret, uri);

            } catch (SQLException | RuntimeException exception) {

                connection.rollback();

                throw exception;

            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    public boolean enableTotp(
            long userId,
            String code
    ) throws SQLException {

        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException(
                    "Verification code is required"
            );
        }

        try (Connection connection = databaseManager.getConnection()) {

            connection.setAutoCommit(false);

            try {
                Optional<TotpRepository.UserTotp> totpOpt =
                        totpRepository.findByUserIdForUpdate(
                                connection,
                                userId
                        );

                if (totpOpt.isEmpty()) {
                    throw new IllegalStateException(
                            "TOTP setup must be initiated first"
                    );
                }

                TotpRepository.UserTotp totp = totpOpt.get();

                if (totp.enabled()) {
                    throw new IllegalStateException(
                            "Two-factor authentication is already enabled"
                    );
                }

                String decryptedSecret = aesGcmService.decryptString(
                        Base64.getEncoder().encodeToString(
                                totp.encryptedSecret()
                        ),
                        "totp:" + userId
                );

                long currentEpoch = Instant.now().getEpochSecond();

                java.util.OptionalLong matchedStepOpt =
                        totpService.getMatchingTimeStep(
                                decryptedSecret,
                                code.trim(),
                                currentEpoch
                        );

                if (matchedStepOpt.isEmpty()) {
                    connection.rollback();
                    return false;
                }

                long matchedStep = matchedStepOpt.getAsLong();

                int updatedRows = totpRepository.compareAndSetTimeStep(
                        connection,
                        userId,
                        matchedStep
                );

                if (updatedRows != 1) {
                    connection.rollback();
                    return false;
                }

                totpRepository.setEnabled(
                        connection,
                        userId,
                        true
                );

                connection.commit();

                securityEventService.logSecurityEvent(
                        "2FA_ENABLED",
                        userId,
                        "127.0.0.1",
                        "INFO",
                        UUID.randomUUID().toString(),
                        "{}"
                );

                return true;

            } catch (SQLException | RuntimeException exception) {

                connection.rollback();

                throw exception;

            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    public void disableTotp(
            long userId,
            char[] password
    ) throws SQLException {

        try {
            if (password == null) {
                throw new IllegalArgumentException(
                        "Password is required"
                );
            }

            try (Connection connection = databaseManager.getConnection()) {

                Optional<UserRepository.Credential> credOpt =
                        userRepository.findCredential(
                                connection,
                                userId
                        );

                if (credOpt.isEmpty()) {
                    throw new SecurityException(
                            "Invalid credentials"
                    );
                }

                boolean valid = passwordService.verifyPassword(
                        password,
                        credOpt.get().passwordHash()
                );

                if (!valid) {
                    throw new SecurityException(
                            "Incorrect password"
                    );
                }

                totpRepository.setEnabled(
                        connection,
                        userId,
                        false
                );

                securityEventService.logSecurityEvent(
                        "2FA_DISABLED",
                        userId,
                        "127.0.0.1",
                        "WARNING",
                        UUID.randomUUID().toString(),
                        "{}"
                );
            }

        } finally {
            if (password != null) {
                Arrays.fill(password, '\0');
            }
        }
    }

    public List<AdminSession> getActiveSessions() throws SQLException {

        try (Connection connection = databaseManager.getConnection()) {
            return sessionRepository.findActiveSessions(connection);
        }
    }

    public long getCurrentSessionId(
            String rawToken
    ) throws SQLException {

        if (rawToken == null || rawToken.isBlank()) {
            throw new SecurityException(
                    "Authentication required"
            );
        }

        String tokenHash = hashToken(rawToken);

        try (Connection connection = databaseManager.getConnection()) {

            return sessionRepository.findActiveSessionId(
                    connection,
                    tokenHash
            ).orElseThrow(() ->
                    new SecurityException(
                            "Current session is invalid or expired"
                    )
            );
        }
    }

    public boolean revokeAdminSession(
            long targetSessionId,
            long currentSessionId,
            long adminId
    ) throws SQLException {

        if (targetSessionId <= 0) {
            throw new IllegalArgumentException(
                    "Invalid session ID"
            );
        }

        if (targetSessionId == currentSessionId) {
            throw new SecurityException(
                    "You cannot revoke your own current session"
            );
        }

        try (Connection connection = databaseManager.getConnection()) {

            connection.setAutoCommit(false);

            try {
                boolean revoked = sessionRepository.revokeById(
                        connection,
                        targetSessionId
                );

                if (!revoked) {
                    connection.rollback();
                    return false;
                }

                auditLogService.recordEvent(
                        connection,
                        "ADMIN_SESSION_REVOKED",
                        adminId,
                        "{\"sessionId\":" + targetSessionId + "}"
                );

                connection.commit();

                securityEventService.logSecurityEvent(
                        "ADMIN_SESSION_REVOKED",
                        adminId,
                        null,
                        "WARNING",
                        UUID.randomUUID().toString(),
                        "{\"sessionId\":" + targetSessionId + "}"
                );

                return true;

            } catch (SQLException | RuntimeException exception) {

                connection.rollback();

                throw exception;

            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    public Optional<UserRepository.User> authenticate(
            String rawToken
    ) throws SQLException {

        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }

        String tokenHash = hashToken(rawToken);

        try (Connection connection = databaseManager.getConnection()) {

            Optional<SessionRepository.Session> session =
                    sessionRepository.findValidSession(
                            connection,
                            tokenHash
                    );

            if (session.isEmpty()) {
                return Optional.empty();
            }

            Optional<UserRepository.User> user =
                    userRepository.findById(
                            connection,
                            session.get().userId()
                    );

            if (user.isEmpty() || !"ACTIVE".equals(user.get().status())) {
                return Optional.empty();
            }

            sessionRepository.updateActivity(
                    connection,
                    tokenHash
            );

            return user;
        }
    }

    public void logout(String rawToken) throws SQLException {

        if (rawToken == null || rawToken.isBlank()) {
            return;
        }

        String tokenHash = hashToken(rawToken);

        try (Connection connection = databaseManager.getConnection()) {
            sessionRepository.revoke(connection, tokenHash);
        }
    }

    private AuthResult createSession(
            UserRepository.User user
    ) throws SQLException {

        byte[] randomBytes = new byte[32];

        secureRandom.nextBytes(randomBytes);

        String rawToken = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(randomBytes);

        Instant expiresAt = Instant.now().plus(SESSION_DURATION);

        try (Connection connection = databaseManager.getConnection()) {

            sessionRepository.create(
                    connection,
                    hashToken(rawToken),
                    user.id(),
                    expiresAt
            );
        }

        return new AuthResult(
                rawToken,
                user,
                expiresAt
        );
    }

    private String hashToken(String token) {

        try {
            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    token.getBytes(StandardCharsets.UTF_8)
            );

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "SHA-256 is not available",
                    exception
            );
        }
    }

    private void validateRegistration(
            String username,
            String email,
            char[] password
    ) {

        if (username == null
                || !username.trim().matches("[A-Za-z0-9_]{3,50}")) {

            throw new IllegalArgumentException(
                    "Username must be 3-50 characters and contain "
                            + "only letters, numbers or underscores"
            );
        }

        if (email == null
                || email.length() > 255
                || !email.trim().matches(
                        "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
                )) {

            throw new IllegalArgumentException(
                    "Enter a valid email address"
            );
        }

        if (password == null) {
            throw new IllegalArgumentException(
                    "Password is required"
            );
        }
    }
}
