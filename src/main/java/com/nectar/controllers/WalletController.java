package com.nectar.controllers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.UserRepository;
import com.nectar.repositories.WalletRepository;
import com.nectar.services.AuthService;
import com.nectar.services.WalletService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;

public final class WalletController implements HttpHandler {

    private final AuthService authService;
    private final WalletService walletService;
    private final ObjectMapper objectMapper = com.nectar.config.JsonConfig.getObjectMapper();

    public WalletController(
            AuthService authService,
            DatabaseManager databaseManager
    ) {
        this.authService = authService;
        this.walletService = new WalletService(databaseManager);
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase();

        if ("OPTIONS".equals(method)) {
            handleCorsPreflight(exchange);
            return;
        }

        try {
            if (!"GET".equals(method)) {
                sendJson(exchange, 405, Map.of(
                        "success", false,
                        "message", "Only GET requests are allowed"
                ));
                return;
            }

            String path = exchange.getRequestURI().getPath();

            if ("/api/wallet".equals(path)) {
                handleWallet(exchange);
            } else if ("/api/wallet/ledger".equals(path)) {
                handleLedger(exchange);
            } else if ("/api/wallet/reconcile".equals(path)) {
                handleReconcile(exchange);
            } else {
                sendJson(exchange, 404, Map.of(
                        "success", false,
                        "message", "Wallet endpoint not found"
                ));
            }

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

    private void handleWallet(HttpExchange exchange) throws SQLException, IOException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        WalletRepository.Wallet wallet = walletService.getWallet(user.id());

        sendJson(exchange, 200, Map.of(
                "success", true,
                "wallet", Map.of(
                        "userId", wallet.userId(),
                        "availableINR", wallet.availableINR(),
                        "reservedINR", wallet.reservedINR(),
                        "availableCHIX", wallet.availableCHIX(),
                        "reservedCHIX", wallet.reservedCHIX(),
                        "totalINR", wallet.availableINR().add(wallet.reservedINR()),
                        "totalCHIX", wallet.availableCHIX().add(wallet.reservedCHIX()),
                        "version", wallet.version()
                )
        ));
    }

    private void handleLedger(HttpExchange exchange) throws SQLException, IOException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        var entries = walletService.getLedger(user.id());

        sendJson(exchange, 200, Map.of(
                "success", true,
                "count", entries.size(),
                "entries", entries
        ));
    }

    private void handleReconcile(HttpExchange exchange) throws SQLException, IOException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        WalletService.ReconciliationResult result = walletService.reconcile(user.id());

        sendJson(exchange, 200, Map.of(
                "success", true,
                "isBalanced", result.isBalanced(),
                "walletINRTotal", result.walletINRTotal(),
                "ledgerINRTotal", result.ledgerINRTotal(),
                "walletCHIXTotal", result.walletCHIXTotal(),
                "ledgerCHIXTotal", result.ledgerCHIXTotal()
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
