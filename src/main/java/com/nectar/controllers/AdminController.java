package com.nectar.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nectar.bots.BotManager;
import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.UserRepository;
import com.nectar.security.AuditLogService;
import com.nectar.security.SecurityEventService;
import com.nectar.services.AuthService;
import com.nectar.trading.TradingService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class AdminController implements HttpHandler {

    private final AuthService authService;
    private final DatabaseManager databaseManager;
    private final TradingService tradingService;
    private final BotManager botManager;
    private final AuditLogService auditLogService;
    private final SecurityEventService securityEventService;
    private final ObjectMapper objectMapper = com.nectar.config.JsonConfig.getObjectMapper();

    public record UserSummary(
            long id,
            String username,
            String email,
            String role,
            String status,
            String availableINR,
            String reservedINR,
            String availableCHIX,
            String reservedCHIX,
            String createdAt
    ) {}

    public AdminController(
            AuthService authService,
            DatabaseManager databaseManager,
            TradingService tradingService,
            BotManager botManager
    ) {
        this.authService = authService;
        this.databaseManager = databaseManager;
        this.tradingService = tradingService;
        this.botManager = botManager;
        this.auditLogService = new AuditLogService(databaseManager);
        this.securityEventService = new SecurityEventService(databaseManager);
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
            UserRepository.User admin = authenticateAdmin(exchange);
            if (admin == null) return;

            if ("GET".equals(method) && "/api/admin/users".equals(path)) {
                handleListUsers(exchange);
            } else if ("POST".equals(method) && path.matches("^/api/admin/users/\\d+/status$")) {
                handleUpdateUserStatus(exchange, path, admin.id());
            } else if ("GET".equals(method) && "/api/admin/bots".equals(path)) {
                handleListBots(exchange);
            } else if ("POST".equals(method) && path.matches("^/api/admin/bots/\\d+/toggle$")) {
                handleToggleBot(exchange, path);
            } else if ("GET".equals(method) && "/api/admin/bot-activity".equals(path)) {
                handleGetBotActivity(exchange);
            } else if ("GET".equals(method) && "/api/admin/sessions".equals(path)) {
    		handleListSessions(exchange);
	    } else if ("POST".equals(method) && path.matches("^/api/admin/sessions/\\d+/revoke$")) {
    		handleRevokeSession(exchange, path, admin);
 	    } else if ("GET".equals(method) && "/api/admin/security-events".equals(path)) {
    		handleGetSecurityEvents(exchange);
            } else if ("GET".equals(method) && "/api/admin/audit-logs".equals(path)) {
                handleGetAuditLogs(exchange);
            } else if ("POST".equals(method) && "/api/admin/audit/verify".equals(path)) {
                handleVerifyAuditChain(exchange);
            } else if ("GET".equals(method) && "/api/admin/health".equals(path)) {
                handleGetSystemHealth(exchange);
            } else {
                sendJson(exchange, 404, Map.of(
                        "success", false,
                        "message", "Admin endpoint not found: " + path
                ));
            }

        } catch (IllegalArgumentException exception) {
            sendJson(exchange, 400, Map.of(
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

    private void handleListUsers(HttpExchange exchange) throws IOException, SQLException {
        List<UserSummary> users = new ArrayList<>();
        String sql = """
                SELECT u.id, u.username, u.email, u.role, u.status, u.created_at,
                       COALESCE(w.available_inr, 0) AS avail_inr,
                       COALESCE(w.reserved_inr, 0) AS res_inr,
                       COALESCE(w.available_chix, 0) AS avail_chix,
                       COALESCE(w.reserved_chix, 0) AS res_chix
                FROM users u
                LEFT JOIN wallets w ON u.id = w.user_id
                ORDER BY u.id ASC
                """;

        try (Connection conn = databaseManager.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                users.add(new UserSummary(
                        rs.getLong("id"),
                        rs.getString("username"),
                        rs.getString("email"),
                        rs.getString("role"),
                        rs.getString("status"),
                        rs.getBigDecimal("avail_inr").toPlainString(),
                        rs.getBigDecimal("res_inr").toPlainString(),
                        rs.getBigDecimal("avail_chix").toPlainString(),
                        rs.getBigDecimal("res_chix").toPlainString(),
                        rs.getTimestamp("created_at").toInstant().toString()
                ));
            }
        }

        sendJson(exchange, 200, Map.of(
                "success", true,
                "count", users.size(),
                "users", users
        ));
    }

    private void handleUpdateUserStatus(HttpExchange exchange, String path, long adminId) throws IOException, SQLException {
        String[] parts = path.split("/");
        long targetUserId = Long.parseLong(parts[4]);

        JsonNode body = readBody(exchange);
        String newStatus = body.get("status").asText().toUpperCase();
        String reason = body.has("reason") ? body.get("reason").asText() : "Administrative action";

        if (!List.of("ACTIVE", "SUSPENDED", "LOCKED").contains(newStatus)) {
            throw new IllegalArgumentException("Invalid status: " + newStatus);
        }

        try (Connection conn = databaseManager.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String updateSql = "UPDATE users SET status = ? WHERE id = ?";
                try (PreparedStatement stmt = conn.prepareStatement(updateSql)) {
                    stmt.setString(1, newStatus);
                    stmt.setLong(2, targetUserId);
                    int updated = stmt.executeUpdate();
                    if (updated == 0) {
                        throw new IllegalArgumentException("User not found: " + targetUserId);
                    }
                }

                auditLogService.recordEvent(
                        conn,
                        "USER_STATUS_UPDATED",
                        adminId,
                        objectMapper.writeValueAsString(Map.of(
                                "targetUserId", targetUserId,
                                "newStatus", newStatus,
                                "reason", reason
                        ))
                );
                conn.commit();
            } catch (SQLException | IOException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }

        sendJson(exchange, 200, Map.of(
                "success", true,
                "message", "User status updated to " + newStatus
        ));
    }

    private void handleListBots(HttpExchange exchange) throws IOException, SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            var bots = botManager.getBotRepository().findAllBots(conn);
            sendJson(exchange, 200, Map.of(
                    "success", true,
                    "botsRunning", botManager.isRunning(),
                    "count", bots.size(),
                    "bots", bots
            ));
        }
    }

    private void handleToggleBot(HttpExchange exchange, String path) throws IOException, SQLException {
        String[] parts = path.split("/");
        long botId = Long.parseLong(parts[4]);

        JsonNode body = readBody(exchange);
        boolean enabled = body.get("enabled").asBoolean();

        try (Connection conn = databaseManager.getConnection()) {
            botManager.getBotRepository().setBotEnabled(conn, botId, enabled);
        }

        sendJson(exchange, 200, Map.of(
                "success", true,
                "message", "Bot enabled state updated to " + enabled
        ));
    }

    private void handleGetBotActivity(HttpExchange exchange) throws IOException, SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            var activity = botManager.getBotRepository().findRecentActivity(conn, 50);
            sendJson(exchange, 200, Map.of(
                    "success", true,
                    "count", activity.size(),
                    "activity", activity
            ));
        }
    }


private void handleListSessions(HttpExchange exchange)
        throws IOException, SQLException {

    String currentToken = extractSessionToken(exchange);
    long currentSessionId = authService.getCurrentSessionId(currentToken);

    var sessions = authService.getActiveSessions();

    sendJson(exchange, 200, Map.of(
            "success", true,
            "count", sessions.size(),
            "currentSessionId", currentSessionId,
            "sessions", sessions
    ));
}

private void handleRevokeSession(
        HttpExchange exchange,
        String path,
        UserRepository.User admin
) throws IOException, SQLException {

    String[] parts = path.split("/");
    long targetSessionId = Long.parseLong(parts[4]);

    String currentToken = extractSessionToken(exchange);
    long currentSessionId = authService.getCurrentSessionId(currentToken);

    boolean revoked = authService.revokeAdminSession(
            targetSessionId,
            currentSessionId,
            admin.id()
    );

    if (!revoked) {
        sendJson(exchange, 404, Map.of(
                "success", false,
                "message", "Active session not found"
        ));
        return;
    }

    sendJson(exchange, 200, Map.of(
            "success", true,
            "message", "Session revoked successfully"
    ));
}

    private void handleGetSecurityEvents(HttpExchange exchange) throws IOException, SQLException {
        var events = securityEventService.getRecentEvents(50);
        sendJson(exchange, 200, Map.of(
                "success", true,
                "count", events.size(),
                "events", events
        ));
    }

    private void handleGetAuditLogs(HttpExchange exchange)
            throws IOException, SQLException {

        var records = auditLogService.getRecentRecords(100);

        sendJson(exchange, 200, Map.of(
                "success", true,
                "count", records.size(),
                "records", records
        ));
    }

    private void handleVerifyAuditChain(HttpExchange exchange) throws IOException, SQLException {
        AuditLogService.AuditVerificationResult result = auditLogService.verifyChain();
        sendJson(exchange, 200, Map.of(
                "success", true,
                "isValid", result.isValid(),
                "verifiedRecordsCount", result.verifiedRecordsCount(),
                "firstBrokenSequence", result.firstBrokenSequence() != null ? result.firstBrokenSequence() : 0,
                "message", result.message()
        ));
    }

    private void handleGetSystemHealth(HttpExchange exchange) throws IOException {
        boolean dbHealthy = databaseManager.isHealthy();
        boolean botRunning = botManager.isRunning();
        var bestBid = tradingService.getMatchingEngine().getOrderBook().getBestBid();
        var bestAsk = tradingService.getMatchingEngine().getOrderBook().getBestAsk();

        sendJson(exchange, 200, Map.of(
                "success", true,
                "system", "NECTAR 2.0 Exchange Simulator",
                "database", dbHealthy ? "UP" : "DOWN",
                "matchingEngine", "UP",
                "botEngine", botRunning ? "RUNNING" : "STOPPED",
                "orderBookState", Map.of(
                        "bestBidPrice", bestBid != null ? bestBid.limitPrice() : "None",
                        "bestAskPrice", bestAsk != null ? bestAsk.limitPrice() : "None"
                )
        ));
    }

    private UserRepository.User authenticateAdmin(HttpExchange exchange) throws SQLException, IOException {
        String token = extractSessionToken(exchange);

        if (token == null) {
            sendJson(exchange, 401, Map.of(
                    "success", false,
                    "message", "Authentication required"
            ));
            return null;
        }

        Optional<UserRepository.User> userOpt = authService.authenticate(token);

        if (userOpt.isEmpty()) {
            sendJson(exchange, 401, Map.of(
                    "success", false,
                    "message", "Invalid or expired session"
            ));
            return null;
        }

        UserRepository.User user = userOpt.get();
        if (!"ADMIN".equalsIgnoreCase(user.role())) {
            sendJson(exchange, 403, Map.of(
                    "success", false,
                    "message", "Administrator privileges required. Access denied."
            ));
            return null;
        }

        return user;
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
