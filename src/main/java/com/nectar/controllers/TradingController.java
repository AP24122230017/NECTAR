package com.nectar.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nectar.repositories.UserRepository;
import com.nectar.services.AuthService;
import com.nectar.trading.MatchingEngine;
import com.nectar.trading.Order;
import com.nectar.trading.TradingService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;

public final class TradingController implements HttpHandler {

    private final AuthService authService;
    private final TradingService tradingService;
    private final ObjectMapper objectMapper = com.nectar.config.JsonConfig.getObjectMapper();

    public TradingController(AuthService authService, TradingService tradingService) {
        this.authService = authService;
        this.tradingService = tradingService;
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
            if ("POST".equals(method) && "/api/orders".equals(path)) {
                handlePlaceOrder(exchange);
            } else if (("DELETE".equals(method) && path.startsWith("/api/orders/"))
                    || ("POST".equals(method) && "/api/orders/cancel".equals(path))) {
                handleCancelOrder(exchange, path);
            } else if ("GET".equals(method) && "/api/orders/open".equals(path)) {
                handleGetOpenOrders(exchange);
            } else if ("GET".equals(method) && "/api/orders/history".equals(path)) {
                handleGetOrderHistory(exchange);
            } else if ("GET".equals(method) && "/api/market/order-book".equals(path)) {
                handleGetOrderBook(exchange);
            } else if ("GET".equals(method) && "/api/market/trades".equals(path)) {
                handleGetRecentTrades(exchange);
            } else if ("GET".equals(method) && "/api/market/ticker".equals(path)) {
                handleGetTicker(exchange);
            } else if ("GET".equals(method) && "/api/portfolio".equals(path)) {
                handleGetPortfolio(exchange);
            } else {
                sendJson(exchange, 404, Map.of(
                        "success", false,
                        "message", "Trading endpoint not found: " + path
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

    private void handlePlaceOrder(HttpExchange exchange) throws IOException, SQLException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        JsonNode body = readBody(exchange);

        String sideStr = requiredText(body, "side").toUpperCase();
        String typeStr = requiredText(body, "type").toUpperCase();
        String qtyStr = requiredText(body, "quantity");

        Order.Side side = Order.Side.valueOf(sideStr);
        Order.OrderType type = Order.OrderType.valueOf(typeStr);
        BigDecimal quantity = new BigDecimal(qtyStr);

        BigDecimal limitPrice = null;
        if (type == Order.OrderType.LIMIT) {
            String priceStr = requiredText(body, "price");
            limitPrice = new BigDecimal(priceStr);
        }

        MatchingEngine.ExecutionResult result = tradingService.placeOrder(
                user.id(), side, type, limitPrice, quantity
        );

        sendJson(exchange, 201, Map.of(
                "success", true,
                "message", "Order placed successfully",
                "order", result.order(),
                "trades", result.trades()
        ));
    }

    private void handleCancelOrder(HttpExchange exchange, String path) throws IOException, SQLException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        long orderId;
        if (path.startsWith("/api/orders/") && !"/api/orders/cancel".equals(path)) {
            String idStr = path.substring("/api/orders/".length());
            orderId = Long.parseLong(idStr);
        } else {
            JsonNode body = readBody(exchange);
            orderId = body.get("orderId").asLong();
        }

        Order cancelledOrder = tradingService.cancelOrder(user.id(), orderId);

        sendJson(exchange, 200, Map.of(
                "success", true,
                "message", "Order cancelled successfully",
                "order", cancelledOrder
        ));
    }

    private void handleGetOpenOrders(HttpExchange exchange) throws IOException, SQLException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        var orders = tradingService.getUserOpenOrders(user.id());

        sendJson(exchange, 200, Map.of(
                "success", true,
                "count", orders.size(),
                "orders", orders
        ));
    }

    private void handleGetOrderHistory(HttpExchange exchange) throws IOException, SQLException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        var orders = tradingService.getUserOrderHistory(user.id(), 50);

        sendJson(exchange, 200, Map.of(
                "success", true,
                "count", orders.size(),
                "orders", orders
        ));
    }

    private void handleGetOrderBook(HttpExchange exchange) throws IOException {
        var depth = tradingService.getOrderBookDepth(20);

        sendJson(exchange, 200, Map.of(
                "success", true,
                "market", "CHIX/INR",
                "orderBook", depth
        ));
    }

    private void handleGetRecentTrades(HttpExchange exchange) throws IOException, SQLException {
        var trades = tradingService.getRecentTrades(50);

        sendJson(exchange, 200, Map.of(
                "success", true,
                "market", "CHIX/INR",
                "count", trades.size(),
                "trades", trades
        ));
    }

    private void handleGetTicker(HttpExchange exchange) throws IOException, SQLException {
        var ticker = tradingService.getTicker();

        sendJson(exchange, 200, Map.of(
                "success", true,
                "market", "CHIX/INR",
                "ticker", ticker
        ));
    }

    private void handleGetPortfolio(HttpExchange exchange) throws IOException, SQLException {
        UserRepository.User user = authenticate(exchange);
        if (user == null) return;

        var portfolio = tradingService.getPortfolio(user.id());

        sendJson(exchange, 200, Map.of(
                "success", true,
                "portfolio", portfolio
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
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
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
