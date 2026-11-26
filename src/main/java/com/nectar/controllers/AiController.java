package com.nectar.controllers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nectar.ai.AiService;
import com.nectar.repositories.UserRepository;
import com.nectar.services.AuthService;
import com.nectar.trading.OrderRepository;
import com.nectar.trading.Trade;
import com.nectar.trading.TradingService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class AiController implements HttpHandler {

    private final AuthService authService;
    private final AiService aiService;
    private final TradingService tradingService;
    private final ObjectMapper objectMapper = com.nectar.config.JsonConfig.getObjectMapper();

    public AiController(AuthService authService, AiService aiService, TradingService tradingService) {
        this.authService = authService;
        this.aiService = aiService;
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
            if ("GET".equals(method) && "/api/ai/market-intelligence".equals(path)) {
                if (authenticate(exchange) == null) return;
                handleMarketIntelligence(exchange);
            } else if ("GET".equals(method) && "/api/ai/predictions".equals(path)) {
                if (authenticate(exchange) == null) return;
                handleGetPredictions(exchange);
            } else if ("GET".equals(method) && "/api/ai/fraud-assessments".equals(path)) {
                if (authenticate(exchange) == null) return;
                handleGetFraudAssessments(exchange);
            } else if ("GET".equals(method) && "/api/ai/bot-recommendations".equals(path)) {
                if (authenticate(exchange) == null) return;
                handleBotRecommendations(exchange);
            } else {
                sendJson(exchange, 404, Map.of(
                        "success", false,
                        "message", "AI endpoint not found: " + path
                ));
            }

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

    private void handleMarketIntelligence(HttpExchange exchange) throws IOException, SQLException {
        OrderRepository.Ticker ticker = tradingService.getTicker();
        List<Trade> recentTrades = tradingService.getRecentTrades(20);

        List<BigDecimal> recentPrices = new ArrayList<>();
        for (int i = recentTrades.size() - 1; i >= 0; i--) {
            recentPrices.add(recentTrades.get(i).executionPrice());
        }

        var intel = aiService.getMarketIntelligence("CHIX/INR", ticker.lastPrice(), recentPrices);

        sendJson(exchange, 200, Map.of(
                "success", true,
                "intelligence", intel
        ));
    }

    private void handleGetPredictions(HttpExchange exchange) throws IOException, SQLException {
        var predictions = aiService.getRecentPredictions(20);

        sendJson(exchange, 200, Map.of(
                "success", true,
                "count", predictions.size(),
                "predictions", predictions
        ));
    }

    private void handleGetFraudAssessments(HttpExchange exchange) throws IOException, SQLException {
        var assessments = aiService.getRecentFraudAssessments(20);

        sendJson(exchange, 200, Map.of(
                "success", true,
                "count", assessments.size(),
                "assessments", assessments
        ));
    }

    private void handleBotRecommendations(HttpExchange exchange) throws IOException, SQLException {
        OrderRepository.Ticker ticker = tradingService.getTicker();
        var rec = aiService.getBotRecommendation(ticker.lastPrice(), new BigDecimal("0.02"), new BigDecimal("0.03"), (int) ticker.tradeCount24h());

        sendJson(exchange, 200, Map.of(
                "success", true,
                "recommendation", rec
        ));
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
