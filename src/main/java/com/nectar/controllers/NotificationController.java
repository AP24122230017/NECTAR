package com.nectar.controllers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nectar.repositories.NotificationRepository;
import com.nectar.repositories.UserRepository;
import com.nectar.services.AuthService;
import com.nectar.services.NotificationService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class NotificationController implements HttpHandler {

    private final AuthService authService;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper =
            com.nectar.config.JsonConfig.getObjectMapper();

    public NotificationController(
            AuthService authService,
            NotificationService notificationService
    ) {
        this.authService = authService;
        this.notificationService = notificationService;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase();
        String path = exchange.getRequestURI().getPath();

        if ("OPTIONS".equals(method)) {
            handleCorsPreflight(exchange);
            return;
        }

        try {
            if ("GET".equals(method) && "/api/notifications".equals(path)) {
                handleGetNotifications(exchange);
            } else if ("GET".equals(method)
                    && "/api/notifications/unread-count".equals(path)) {
                handleUnreadCount(exchange);
            } else if ("PUT".equals(method)
                    && "/api/notifications/read-all".equals(path)) {
                handleMarkAllAsRead(exchange);
            } else if ("PUT".equals(method)
                    && path.matches("/api/notifications/[0-9]+/read")) {
                handleMarkAsRead(exchange, path);
            } else {
                sendJson(exchange, 404, Map.of(
                        "success", false,
                        "message", "Notification endpoint not found"
                ));
            }

        } catch (IllegalArgumentException exception) {
            sendJson(exchange, 400, Map.of(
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

    private void handleGetNotifications(HttpExchange exchange)
            throws SQLException, IOException {

        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        int limit = 50;
        String query = exchange.getRequestURI().getRawQuery();

        if (query != null) {
            for (String parameter : query.split("&")) {
                String[] parts = parameter.split("=", 2);

                if ("limit".equals(parts[0])) {
                    if (parts.length < 2) {
                        throw new IllegalArgumentException("Invalid limit");
                    }

                    try {
                        limit = Integer.parseInt(parts[1]);
                    } catch (NumberFormatException exception) {
                        throw new IllegalArgumentException("Invalid limit");
                    }
                }
            }
        }

        List<NotificationRepository.Notification> notifications =
                notificationService.getNotifications(user.id(), limit);

        sendJson(exchange, 200, Map.of(
                "success", true,
                "count", notifications.size(),
                "notifications", notifications
        ));
    }

    private void handleUnreadCount(HttpExchange exchange)
            throws SQLException, IOException {

        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        long unreadCount =
                notificationService.getUnreadCount(user.id());

        sendJson(exchange, 200, Map.of(
                "success", true,
                "unreadCount", unreadCount
        ));
    }

    private void handleMarkAsRead(HttpExchange exchange, String path)
            throws SQLException, IOException {

        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        String[] parts = path.split("/");
        long notificationId;

        try {
            notificationId = Long.parseLong(parts[3]);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Invalid notification ID");
        }

        if (notificationId <= 0) {
            throw new IllegalArgumentException("Invalid notification ID");
        }

        boolean updated = notificationService.markAsRead(
                user.id(),
                notificationId
        );

        if (!updated) {
            sendJson(exchange, 404, Map.of(
                    "success", false,
                    "message", "Notification not found"
            ));
            return;
        }

        sendJson(exchange, 200, Map.of(
                "success", true,
                "message", "Notification marked as read"
        ));
    }

    private void handleMarkAllAsRead(HttpExchange exchange)
            throws SQLException, IOException {

        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        int updatedCount =
                notificationService.markAllAsRead(user.id());

        sendJson(exchange, 200, Map.of(
                "success", true,
                "updatedCount", updatedCount,
                "message", "All notifications marked as read"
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

    private String extractSessionToken(HttpExchange exchange) {
        String cookieHeader =
                exchange.getRequestHeaders().getFirst("Cookie");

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
                exchange.getRequestHeaders().getFirst("Authorization");

        if (authorization != null && authorization.startsWith("Bearer ")) {
            String token = authorization.substring(7).trim();
            return token.isBlank() ? null : token;
        }

        return null;
    }

    private void handleCorsPreflight(HttpExchange exchange)
            throws IOException {

        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Origin", "*"
        );
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Methods", "GET, PUT, OPTIONS"
        );
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Headers",
                "Content-Type, Authorization"
        );

        exchange.sendResponseHeaders(204, -1);
        exchange.close();
    }

    private void sendJson(
            HttpExchange exchange,
            int status,
            Object response
    ) throws IOException {

        byte[] responseBytes = objectMapper.writeValueAsString(response)
                .getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set(
                "Content-Type", "application/json; charset=UTF-8"
        );
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Origin", "*"
        );

        exchange.sendResponseHeaders(status, responseBytes.length);
        exchange.getResponseBody().write(responseBytes);
    }
}
