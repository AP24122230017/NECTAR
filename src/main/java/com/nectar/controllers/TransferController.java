package com.nectar.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nectar.repositories.UserRepository;
import com.nectar.services.AuthService;
import com.nectar.services.TransferService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

public final class TransferController implements HttpHandler {

    private final AuthService authService;
    private final TransferService transferService;
    private final ObjectMapper objectMapper = com.nectar.config.JsonConfig.getObjectMapper();

    public TransferController(AuthService authService, TransferService transferService) {
        this.authService = authService;
        this.transferService = transferService;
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
            if ("POST".equals(method) && "/api/transfers/resolve".equals(path)) {
                handleResolveRecipient(exchange);
            } else if ("POST".equals(method) && "/api/transfers".equals(path)) {
                handleCreateTransfer(exchange);
            } else if ("GET".equals(method) && "/api/transfers".equals(path)) {
                handleGetTransfers(exchange);
            } else if ("POST".equals(method) && "/api/security/keys".equals(path)) {
                handleRegisterKey(exchange);
            } else if ("GET".equals(method) && "/api/security/keys".equals(path)) {
                handleGetKey(exchange);
            } else {
                sendJson(exchange, 404, Map.of(
                        "success", false,
                        "message", "Endpoint not found: " + path
                ));
            }

        } catch (IllegalArgumentException exception) {
            sendJson(exchange, 400, Map.of(
                    "success", false,
                    "message", exception.getMessage()
            ));
        } catch (IllegalStateException exception) {
            sendJson(exchange, 409, Map.of(
                    "success", false,
                    "message", exception.getMessage()
            ));
        } catch (SecurityException exception) {
            sendJson(exchange, 403, Map.of(
                    "success", false,
                    "message", exception.getMessage()
            ));
        } catch (SQLException exception) {
            sendJson(exchange, 500, Map.of(
                    "success", false,
                    "message", "Database operation failed: " + exception.getMessage()
            ));
        } catch (Exception exception) {
            sendJson(exchange, 500, Map.of(
                    "success", false,
                    "message", "Internal server error: " + exception.getMessage()
            ));
        } finally {
            exchange.close();
        }
    }

    private void handleResolveRecipient(HttpExchange exchange) throws IOException, SQLException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        JsonNode body = readBody(exchange);
        String identifier = requiredText(body, "recipient");
        TransferService.Recipient recipient = transferService.resolveRecipient(user.id(), identifier);
        sendJson(exchange, 200, Map.of(
                "success", true,
                "recipient", Map.of(
                        "id", recipient.id(),
                        "username", recipient.username()
                )
        ));
    }

    private void handleCreateTransfer(HttpExchange exchange) throws IOException, SQLException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        JsonNode body = readBody(exchange);

        String recipient = requiredText(body, "recipient");
        String amountStr = requiredText(body, "amount");
        String nonce = requiredText(body, "nonce");
        String signature = requiredText(body, "signature");
        String idempotencyKey = requiredText(body, "idempotencyKey");
        String expiresAtStr = requiredText(body, "expiresAt");

        BigDecimal amount = new BigDecimal(amountStr);
        Instant expiresAt = Instant.parse(expiresAtStr);

        var transfer = transferService.executeTransfer(
                user.id(), recipient, amount, nonce, signature, idempotencyKey, expiresAt
        );

        sendJson(exchange, 201, Map.of(
                "success", true,
                "message", "Transfer executed successfully",
                "transfer", transfer
        ));
    }

    private void handleGetTransfers(HttpExchange exchange) throws IOException, SQLException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        var transfers = transferService.getUserTransfers(user.id(), 50);

        sendJson(exchange, 200, Map.of(
                "success", true,
                "count", transfers.size(),
                "transfers", transfers
        ));
    }

    private void handleRegisterKey(HttpExchange exchange) throws IOException, SQLException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        JsonNode body = readBody(exchange);
        String keyId = requiredText(body, "keyId");
        String publicKey = requiredText(body, "publicKey");

        long keyRecordId = transferService.registerSigningKey(user.id(), keyId, publicKey);

        sendJson(exchange, 201, Map.of(
                "success", true,
                "message", "ECDSA P-256 signing key registered successfully",
                "keyId", keyId,
                "recordId", keyRecordId
        ));
    }

    private void handleGetKey(HttpExchange exchange) throws IOException, SQLException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        var keyOpt = transferService.getActiveSigningKey(user.id());

        if (keyOpt.isEmpty()) {
            sendJson(exchange, 200, Map.of(
                    "success", true,
                    "hasKey", false
            ));
            return;
        }

        sendJson(exchange, 200, Map.of(
                "success", true,
                "hasKey", true,
                "key", keyOpt.get()
        ));
    }

    private UserRepository.User authenticate(HttpExchange exchange) throws SQLException, IOException {
        String token = extractSessionToken(exchange);

        if (token == null) {
            sendJson(exchange, 401, Map.of(
                    "success", false,
                    "message", "Authentication required"
            ));
            return null;
        }

        Optional<UserRepository.User> user = authService.authenticate(token);

        if (user.isEmpty()) {
            sendJson(exchange, 401, Map.of(
                    "success", false,
                    "message", "Invalid or expired session"
            ));
            return null;
        }

        return user.get();
    }

    private String extractSessionToken(HttpExchange exchange) {
        String cookieHeader = exchange.getRequestHeaders().getFirst("Cookie");

        if (cookieHeader != null) {
            for (String cookie : cookieHeader.split(";")) {
                String trimmed = cookie.trim();
                if (trimmed.startsWith("NECTAR_SESSION=")) {
                    String token = trimmed.substring("NECTAR_SESSION=".length());
                    return token.isBlank() ? null : token;
                }
            }
        }

        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            String token = authorization.substring(7).trim();
            return token.isBlank() ? null : token;
        }

        return null;
    }

    private void handleCorsPreflight(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization");
        exchange.sendResponseHeaders(204, -1);
        exchange.close();
    }

    private JsonNode readBody(HttpExchange exchange) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");

        if (contentType == null || !contentType.toLowerCase().startsWith("application/json")) {
            throw new IllegalArgumentException("Content-Type must be application/json");
        }

        byte[] bytes = exchange.getRequestBody().readNBytes(16 * 1024 + 1);

        if (bytes.length > 16 * 1024) {
            throw new IllegalArgumentException("Request body is too large");
        }

        JsonNode body = objectMapper.readTree(bytes);

        if (body == null || !body.isObject()) {
            throw new IllegalArgumentException("Invalid JSON request body");
        }

        return body;
    }

    private String requiredText(JsonNode body, String field) {
        JsonNode value = body.get(field);

        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }

        return value.asText();
    }

    private void sendJson(HttpExchange exchange, int status, Object response) throws IOException {
        byte[] responseBytes = objectMapper.writeValueAsString(response)
                .getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");

        exchange.sendResponseHeaders(status, responseBytes.length);
        exchange.getResponseBody().write(responseBytes);
    }
}
