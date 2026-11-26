
package com.nectar.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nectar.config.AppConfig;
import com.nectar.repositories.UserRepository;
import com.nectar.services.AuthService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public final class AuthController implements HttpHandler {

    private static final int MAX_BODY_SIZE = 16 * 1024;

    private static final boolean HTTPS_ENABLED =
            Boolean.parseBoolean(AppConfig.get("server.https", "false"));

    private static final Set<String> TRUSTED_PROXY_IPS =
            Arrays.stream(
                    AppConfig.get("server.trusted-proxies", "").split(",")
            )
                    .map(String::trim)
                    .filter(value -> !value.isBlank())
                    .map(AuthController::normalizeIp)
                    .filter(Optional::isPresent)
                    .map(Optional::get)
                    .collect(Collectors.toUnmodifiableSet());

    private final AuthService authService;

    private final ObjectMapper objectMapper =
            com.nectar.config.JsonConfig.getObjectMapper();

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {

        String method = exchange.getRequestMethod().toUpperCase();

        if ("OPTIONS".equals(method)) {
            handleCorsPreflight(exchange);
            return;
        }

        String path = exchange.getRequestURI().getPath();

        try {

            if ("POST".equals(method)
                    && "/api/auth/register".equals(path)) {

                handleRegister(exchange);

            } else if ("POST".equals(method)
                    && "/api/auth/login".equals(path)) {

                handleLogin(exchange);

            } else if ("POST".equals(method)
                    && "/api/auth/verify-2fa".equals(path)) {

                handleVerify2Fa(exchange);

            } else if ("POST".equals(method)
                    && "/api/auth/logout".equals(path)) {

                handleLogout(exchange);

            } else if ("GET".equals(method)
                    && "/api/auth/me".equals(path)) {

                handleCurrentUser(exchange);

            } else if ("GET".equals(method)
                    && "/api/auth/2fa/setup".equals(path)) {

                handle2FaSetup(exchange);

            } else if ("POST".equals(method)
                    && "/api/auth/2fa/enable".equals(path)) {

                handle2FaEnable(exchange);

            } else if ("POST".equals(method)
                    && "/api/auth/2fa/disable".equals(path)) {

                handle2FaDisable(exchange);

            } else {

                sendJson(exchange, 404, Map.of(
                        "success", false,
                        "message", "Authentication endpoint not found: " + path
                ));
            }

        } catch (IllegalArgumentException exception) {

            sendJson(exchange, 400, Map.of(
                    "success", false,
                    "message", exception.getMessage()
            ));

        } catch (SecurityException exception) {

            sendJson(exchange, 401, Map.of(
                    "success", false,
                    "message", exception.getMessage()
            ));

        } catch (SQLException exception) {

            sendJson(exchange, 500, Map.of(
                    "success", false,
                    "message", "Database operation failed"
            ));

        } catch (Exception exception) {

            sendJson(exchange, 500, Map.of(
                    "success", false,
                    "message", "Internal server error"
            ));

        } finally {
            exchange.close();
        }
    }

    private void handleRegister(HttpExchange exchange)
            throws IOException, SQLException {

        JsonNode body = readBody(exchange);

        String username = requiredText(body, "username");
        String email = requiredText(body, "email");
        String password = requiredText(body, "password");

        AuthService.AuthResult result = authService.register(
                username,
                email,
                password.toCharArray()
        );

        setSessionCookie(exchange, result.token());

        sendJson(exchange, 201, Map.of(
                "success", true,
                "message", "Registration successful",
                "token", result.token(),
                "user", userResponse(result.user())
        ));
    }

    private void handleLogin(HttpExchange exchange)
            throws IOException, SQLException {

        JsonNode body = readBody(exchange);

        String identifier = requiredText(body, "identifier");
        String password = requiredText(body, "password");
        String ipAddress = getClientIp(exchange);

        AuthService.LoginResult loginResult = authService.login(
                identifier,
                password.toCharArray(),
                ipAddress
        );

        if (loginResult.requires2FA()) {

            sendJson(exchange, 200, Map.of(
                    "success", true,
                    "requires2FA", true,
                    "preAuthToken", loginResult.preAuthToken(),
                    "message", "Two-factor authentication code required"
            ));

            return;
        }

        setSessionCookie(
                exchange,
                loginResult.authResult().token()
        );

        sendJson(exchange, 200, Map.of(
                "success", true,
                "requires2FA", false,
                "message", "Login successful",
                "token", loginResult.authResult().token(),
                "user", userResponse(loginResult.authResult().user())
        ));
    }

    private void handleVerify2Fa(HttpExchange exchange)
            throws IOException, SQLException {

        JsonNode body = readBody(exchange);

        String preAuthToken = requiredText(body, "preAuthToken");
        String code = requiredText(body, "code");
        String ipAddress = getClientIp(exchange);

        AuthService.AuthResult result =
                authService.verify2Fa(
                        preAuthToken,
                        code,
                        ipAddress
                );

        setSessionCookie(exchange, result.token());

        sendJson(exchange, 200, Map.of(
                "success", true,
                "message", "Two-factor authentication successful",
                "token", result.token(),
                "user", userResponse(result.user())
        ));
    }

    private void handle2FaSetup(HttpExchange exchange)
            throws IOException, SQLException {

        UserRepository.User user = authenticate(exchange);

        if (user == null) return;

        AuthService.TotpSetupData setupData =
                authService.setupTotp(user.id());

        sendJson(exchange, 200, Map.of(
                "success", true,
                "secret", setupData.secret(),
                "otpAuthUri", setupData.otpAuthUri()
        ));
    }

    private void handle2FaEnable(HttpExchange exchange)
            throws IOException, SQLException {

        UserRepository.User user = authenticate(exchange);

        if (user == null) return;

        JsonNode body = readBody(exchange);

        String code = requiredText(body, "code");

        boolean enabled = authService.enableTotp(
                user.id(),
                code
        );

        if (!enabled) {

            sendJson(exchange, 400, Map.of(
                    "success", false,
                    "message", "Invalid verification code. Please check your authenticator app."
            ));

            return;
        }

        sendJson(exchange, 200, Map.of(
                "success", true,
                "message", "Two-factor authentication enabled successfully"
        ));
    }

    private void handle2FaDisable(HttpExchange exchange)
            throws IOException, SQLException {

        UserRepository.User user = authenticate(exchange);

        if (user == null) return;

        JsonNode body = readBody(exchange);

        String password = requiredText(body, "password");

        authService.disableTotp(
                user.id(),
                password.toCharArray()
        );

        sendJson(exchange, 200, Map.of(
                "success", true,
                "message", "Two-factor authentication disabled"
        ));
    }

    private void handleLogout(HttpExchange exchange)
            throws SQLException, IOException {

        String token = extractSessionToken(exchange);

        if (token != null) {
            authService.logout(token);
        }

        String secureFlag = HTTPS_ENABLED ? "; Secure" : "";

        exchange.getResponseHeaders().set(
                "Set-Cookie",
                "NECTAR_SESSION=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0"
                        + secureFlag
        );

        sendJson(exchange, 200, Map.of(
                "success", true,
                "message", "Logged out successfully"
        ));
    }

    private void handleCurrentUser(HttpExchange exchange)
            throws SQLException, IOException {

        UserRepository.User user = authenticate(exchange);

        if (user == null) return;

        sendJson(exchange, 200, Map.of(
                "success", true,
                "user", userResponse(user)
        ));
    }

    private UserRepository.User authenticate(HttpExchange exchange)
            throws SQLException, IOException {

        String token = extractSessionToken(exchange);

        if (token == null) {

            sendJson(exchange, 401, Map.of(
                    "success", false,
                    "message", "Authentication required"
            ));

            return null;
        }

        Optional<UserRepository.User> user =
                authService.authenticate(token);

        if (user.isEmpty()) {

            sendJson(exchange, 401, Map.of(
                    "success", false,
                    "message", "Invalid or expired session"
            ));

            return null;
        }

        return user.get();
    }

    private void setSessionCookie(
            HttpExchange exchange,
            String token
    ) {

        String secureFlag = HTTPS_ENABLED ? "; Secure" : "";

        exchange.getResponseHeaders().set(
                "Set-Cookie",
                "NECTAR_SESSION=" + token
                        + "; HttpOnly; SameSite=Strict; Path=/; Max-Age=43200"
                        + secureFlag
        );
    }

    /**
     * Uses X-Forwarded-For only when the immediate remote address
     * belongs to an explicitly configured trusted proxy.
     */
    private String getClientIp(HttpExchange exchange) {

        String remoteIp = "127.0.0.1";

        if (exchange.getRemoteAddress() != null
                && exchange.getRemoteAddress().getAddress() != null) {

            remoteIp = exchange.getRemoteAddress()
                    .getAddress()
                    .getHostAddress();
        }

        Optional<String> normalizedRemoteIp =
                normalizeIp(remoteIp);

        if (normalizedRemoteIp.isEmpty()
                || !TRUSTED_PROXY_IPS.contains(
                        normalizedRemoteIp.get()
                )) {

            return remoteIp;
        }

        String forwarded =
                exchange.getRequestHeaders()
                        .getFirst("X-Forwarded-For");

        if (forwarded == null || forwarded.isBlank()) {
            return remoteIp;
        }

        String[] forwardedAddresses = forwarded.split(",");

        // Use the rightmost address supplied by the trusted proxy.
        String candidate = forwardedAddresses[
                forwardedAddresses.length - 1
        ].trim();

        return normalizeIp(candidate).orElse(remoteIp);
    }

    /**
     * Normalizes an IP literal without accepting hostnames or DNS names.
     */
    private static Optional<String> normalizeIp(String address) {

        if (address == null || address.isBlank()) {
            return Optional.empty();
        }

        String value = address.trim();

        // Only allow characters used in IPv4 and IPv6 literals.
        if (!value.matches("[0-9a-fA-F:.]+")) {
            return Optional.empty();
        }

        try {

            return Optional.of(
                    InetAddress.getByName(value).getHostAddress()
            );

        } catch (UnknownHostException exception) {
            return Optional.empty();
        }
    }

    private void handleCorsPreflight(HttpExchange exchange)
            throws IOException {

        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Origin",
                "*"
        );

        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Methods",
                "GET, POST, PUT, DELETE, OPTIONS"
        );

        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Headers",
                "Content-Type, Authorization"
        );

        exchange.getResponseHeaders().set(
                "Access-Control-Max-Age",
                "86400"
        );

        exchange.sendResponseHeaders(204, -1);
        exchange.close();
    }

    private JsonNode readBody(HttpExchange exchange)
            throws IOException {

        String contentType =
                exchange.getRequestHeaders()
                        .getFirst("Content-Type");

        if (contentType == null
                || !contentType.toLowerCase().startsWith(
                        "application/json"
                )) {

            throw new IllegalArgumentException(
                    "Content-Type must be application/json"
            );
        }

        byte[] bytes = exchange.getRequestBody()
                .readNBytes(MAX_BODY_SIZE + 1);

        if (bytes.length > MAX_BODY_SIZE) {

            throw new IllegalArgumentException(
                    "Request body is too large"
            );
        }

        JsonNode body = objectMapper.readTree(bytes);

        if (body == null || !body.isObject()) {

            throw new IllegalArgumentException(
                    "Invalid JSON request body"
            );
        }

        return body;
    }

    private String requiredText(
            JsonNode body,
            String field
    ) {

        JsonNode value = body.get(field);

        if (value == null
                || !value.isTextual()
                || value.asText().isBlank()) {

            throw new IllegalArgumentException(
                    field + " is required"
            );
        }

        return value.asText();
    }

    private String extractSessionToken(HttpExchange exchange) {

        String cookieHeader =
                exchange.getRequestHeaders()
                        .getFirst("Cookie");

        if (cookieHeader != null) {

            for (String cookie : cookieHeader.split(";")) {

                String trimmed = cookie.trim();

                if (trimmed.startsWith("NECTAR_SESSION=")) {

                    String token = trimmed.substring(
                            "NECTAR_SESSION=".length()
                    );

                    return token.isBlank() ? null : token;
                }
            }
        }

        String authorization =
                exchange.getRequestHeaders()
                        .getFirst("Authorization");

        if (authorization != null
                && authorization.startsWith("Bearer ")) {

            String token = authorization.substring(7).trim();

            return token.isBlank() ? null : token;
        }

        return null;
    }

    private Map<String, Object> userResponse(
            UserRepository.User user
    ) {

        return Map.of(
                "id", user.id(),
                "username", user.username(),
                "email", user.email(),
                "role", user.role(),
                "status", user.status()
        );
    }

    private void sendJson(
            HttpExchange exchange,
            int status,
            Object response
    ) throws IOException {

        byte[] responseBytes = objectMapper
                .writeValueAsString(response)
                .getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json; charset=UTF-8"
        );

        exchange.getResponseHeaders().set(
                "Cache-Control",
                "no-store"
        );

        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Origin",
                "*"
        );

        exchange.sendResponseHeaders(
                status,
                responseBytes.length
        );

        exchange.getResponseBody().write(responseBytes);
    }
}
