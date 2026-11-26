package com.nectar.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nectar.persistence.DatabaseManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

public final class AiService {

    private static final Logger LOGGER = Logger.getLogger(AiService.class.getName());

    private final AiConfig config;
    private final DatabaseManager databaseManager;
    private final AiRepository aiRepository;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = com.nectar.config.JsonConfig.getObjectMapper();

    private long marketModelId = 1;
    private long fraudModelId = 2;

    public record MarketIntelligence(
            String symbol,
            String direction,
            BigDecimal confidence,
            BigDecimal referencePrice,
            BigDecimal predictedPrice,
            int horizonSeconds,
            Map<String, Object> featuresAnalyzed,
            String methodology
    ) {}

    public record FraudEvaluation(
            BigDecimal riskScore,
            String riskLevel,
            List<String> detectedPatterns,
            boolean flagged,
            String methodology
    ) {}

    public record BotStrategyRecommendation(
            String marketCondition,
            String recommendedStrategy,
            BigDecimal confidence,
            Map<String, Object> decisionReason,
            String methodology
    ) {}

    public AiService(DatabaseManager databaseManager) {
        this.config = new AiConfig();
        this.databaseManager = databaseManager;
        this.aiRepository = new AiRepository();
        this.httpClient = HttpClient.newBuilder()
                // Force HTTP/1.1 for compatibility with the local Uvicorn/ASGI server.
                // This avoids protocol-upgrade ambiguity on the localhost connection.
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(config.getRequestTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        initializeModelRegistry();
    }


    /**
     * Builds an explicit UTF-8 JSON POST request for the local FastAPI service.
     * Using a byte-array publisher gives HttpClient a known content length and
     * avoids relying on a streaming request body for these small JSON payloads.
     */
    private HttpRequest buildJsonPostRequest(String path, String jsonPayload) {
        byte[] body = jsonPayload.getBytes(StandardCharsets.UTF_8);
        URI uri = URI.create(config.getServiceUrl() + path);

        return HttpRequest.newBuilder()
                .uri(uri)
                .version(HttpClient.Version.HTTP_1_1)
                .timeout(config.getRequestTimeout())
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
    }

    private void initializeModelRegistry() {
        try (Connection conn = databaseManager.getConnection()) {
            this.marketModelId = aiRepository.ensureModelRegistered(
                    conn, "chix_market_predictor", "MARKET_PREDICTION", "v1.0", "RollingMomentumVolatilityForecast"
            );
            this.fraudModelId = aiRepository.ensureModelRegistered(
                    conn, "chix_fraud_detector", "FRAUD_DETECTION", "v1.0", "HeuristicTransferThresholdRules"
            );
            aiRepository.ensureModelRegistered(
                    conn, "adaptive_bot_recommender", "BOT_STRATEGY", "v1.0", "HeuristicMarketRegimeRules"
            );
        } catch (SQLException e) {
            LOGGER.warning("Could not initialize AI model registry: " + e.getMessage());
        }
    }

    public MarketIntelligence getMarketIntelligence(
            String symbol,
            BigDecimal currentPrice,
            List<BigDecimal> recentPrices
    ) {
        if (currentPrice == null || currentPrice.signum() <= 0) {
            throw new IllegalArgumentException("A positive market price is required for prediction.");
        }

        String marketSymbol = symbol != null && !symbol.isBlank() ? symbol : "CHIX/INR";
        List<BigDecimal> safePrices = recentPrices == null
                ? new ArrayList<>()
                : recentPrices.stream()
                    .filter(price -> price != null && price.signum() > 0)
                    .limit(1000)
                    .toList();

        MarketIntelligence result = null;

        try {
            Map<String, Object> requestBody = Map.of(
                    "symbol", marketSymbol,
                    "current_price", currentPrice.doubleValue(),
                    "recent_prices", safePrices.stream()
                            .map(BigDecimal::doubleValue)
                            .toList(),
                    "horizon_seconds", 300
            );

            String jsonPayload = objectMapper.writeValueAsString(requestBody);
            HttpRequest request = buildJsonPostRequest(
                    "/api/ai/market-intelligence", jsonPayload);

            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            if (response.statusCode() == 200) {
                JsonNode root = objectMapper.readTree(response.body());
                String direction = root.path("direction").asText("SIDEWAYS");
                BigDecimal confidence = BigDecimal.valueOf(root.path("confidence").asDouble(0.50))
                        .setScale(4, RoundingMode.HALF_UP);
                BigDecimal refPrice = BigDecimal.valueOf(root.path("reference_price").asDouble())
                        .setScale(2, RoundingMode.HALF_UP);
                BigDecimal predPrice = BigDecimal.valueOf(root.path("predicted_price").asDouble())
                        .setScale(2, RoundingMode.HALF_UP);
                int horizon = root.path("horizon_seconds").asInt(300);
                String methodology = root.path("methodology")
                        .asText("heuristic_rolling_momentum_volatility");

                Map<String, Object> features = objectMapper.convertValue(
                        root.path("features_analyzed"),
                        objectMapper.getTypeFactory()
                                .constructMapType(Map.class, String.class, Object.class)
                );

                result = new MarketIntelligence(
                        marketSymbol, direction, confidence, refPrice, predPrice,
                        horizon, features, methodology
                );
            } else {
                LOGGER.warning("AI market prediction service returned HTTP "
                        + response.statusCode() + ": " + response.body());
            }
        } catch (Exception e) {
            LOGGER.warning("AI market prediction service failed: " + e.getMessage()
                    + ". Using the local market forecast.");
        }

        if (result == null) {
            String direction = "SIDEWAYS";
            BigDecimal predictedPrice = currentPrice;
            BigDecimal confidence = new BigDecimal("0.5000");
            Map<String, Object> features = Map.of(
                    "sample_size", safePrices.size(),
                    "fallback", true
            );

            if (safePrices.size() >= 2) {
                BigDecimal first = safePrices.get(0);
                BigDecimal last = safePrices.get(safePrices.size() - 1);
                BigDecimal change = last.subtract(first)
                        .divide(first, 8, RoundingMode.HALF_UP);

                if (change.compareTo(new BigDecimal("0.001")) > 0) {
                    direction = "BULLISH";
                } else if (change.compareTo(new BigDecimal("-0.001")) < 0) {
                    direction = "BEARISH";
                }

                BigDecimal boundedChange = change
                        .multiply(new BigDecimal("0.35"))
                        .max(new BigDecimal("-0.02"))
                        .min(new BigDecimal("0.02"));
                predictedPrice = currentPrice
                        .multiply(BigDecimal.ONE.add(boundedChange))
                        .setScale(2, RoundingMode.HALF_UP);
                confidence = new BigDecimal("0.5000")
                        .add(change.abs().min(new BigDecimal("0.30")))
                        .min(new BigDecimal("0.8000"));
                features = Map.of(
                        "sample_size", safePrices.size(),
                        "sample_change", change,
                        "fallback", true
                );
            }

            result = new MarketIntelligence(
                    marketSymbol, direction, confidence, currentPrice,
                    predictedPrice, 300, features, "java_fallback_momentum"
            );
        }

        // Store both successful Python forecasts and Java fallback forecasts.
        try (Connection conn = databaseManager.getConnection()) {
            aiRepository.recordPrediction(
                    conn,
                    marketModelId,
                    result.symbol(),
                    result.direction(),
                    result.confidence(),
                    result.horizonSeconds(),
                    result.referencePrice(),
                    result.predictedPrice(),
                    Instant.now().plusSeconds(result.horizonSeconds())
            );
        } catch (SQLException e) {
            LOGGER.severe("Could not persist market prediction: " + e.getMessage());
        }

        return result;
    }

    public FraudEvaluation evaluateFraud(
            Long userId,
            String txType,
            BigDecimal amount,
            int velocity1h,
            BigDecimal totalAmount1h
    ) {
        try {
            Map<String, Object> requestBody = Map.of(
                    "user_id", userId != null ? userId : 0,
                    "transaction_type", txType != null ? txType : "P2P_TRANSFER",
                    "amount", amount.doubleValue(),
                    "velocity_count_1h", velocity1h,
                    "total_amount_1h", totalAmount1h != null ? totalAmount1h.doubleValue() : 0.0
            );

            String jsonPayload = objectMapper.writeValueAsString(requestBody);
            HttpRequest request = buildJsonPostRequest(
                    "/api/ai/fraud-detection", jsonPayload);

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 200) {
                JsonNode root = objectMapper.readTree(response.body());
                BigDecimal score = BigDecimal.valueOf(root.get("risk_score").asDouble()).setScale(4, RoundingMode.HALF_UP);
                String level = root.get("risk_level").asText();
                boolean flagged = root.get("flagged").asBoolean();
                String methodology = root.path("methodology")
                        .asText("heuristic_fraud_rules");

                List<String> patterns = new ArrayList<>();
                if (root.has("detected_patterns") && root.get("detected_patterns").isArray()) {
                    for (JsonNode p : root.get("detected_patterns")) {
                        patterns.add(p.asText());
                    }
                }

                // Persist assessment
                try (Connection conn = databaseManager.getConnection()) {
                    aiRepository.recordFraudAssessment(
                            conn, fraudModelId, userId, txType, "TX_" + System.currentTimeMillis(), score, level, objectMapper.writeValueAsString(patterns)
                    );
                } catch (SQLException ignored) {}

                return new FraudEvaluation(score, level, patterns, flagged, methodology);
            }
        } catch (Exception e) {
            LOGGER.info("AI fraud service not available (" + e.getMessage() + "). Applying rule-based fallback.");
        }

        // Safe Fallback Rule Engine
        BigDecimal score = new BigDecimal("0.0500");
        List<String> patterns = new ArrayList<>();
        if (velocity1h > 10) {
            score = score.add(new BigDecimal("0.40"));
            patterns.add("TRANSFER_BURST: >10 transfers in 1h");
        }
        if (amount.compareTo(new BigDecimal("500")) > 0) {
            score = score.add(new BigDecimal("0.35"));
            patterns.add("LARGE_TRANSFER: >500 CHIX");
        }

        String level = score.compareTo(new BigDecimal("0.60")) >= 0 ? "HIGH" : (score.compareTo(new BigDecimal("0.30")) >= 0 ? "MEDIUM" : "LOW");
        return new FraudEvaluation(
                score, level, patterns, "HIGH".equals(level), "heuristic_fallback");
    }

    public BotStrategyRecommendation getBotRecommendation(
            BigDecimal currentPrice,
            BigDecimal spreadPct,
            BigDecimal volatilityPct,
            int tradeCount
    ) {
        try {
            Map<String, Object> requestBody = Map.of(
                    "current_price", currentPrice.doubleValue(),
                    "spread_pct", spreadPct != null ? spreadPct.doubleValue() : 0.01,
                    "volatility_pct", volatilityPct != null ? volatilityPct.doubleValue() : 0.02,
                    "recent_trade_count", tradeCount
            );

            String jsonPayload = objectMapper.writeValueAsString(requestBody);
            HttpRequest request = buildJsonPostRequest(
                    "/api/ai/bot-recommendations", jsonPayload);

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 200) {
                JsonNode root = objectMapper.readTree(response.body());
                String condition = root.get("market_condition").asText();
                String strategy = root.get("recommended_strategy").asText();
                BigDecimal conf = BigDecimal.valueOf(root.get("recommendation_confidence").asDouble()).setScale(4, RoundingMode.HALF_UP);
                String methodology = root.path("methodology")
                        .asText("heuristic_bot_rules");
                return new BotStrategyRecommendation(
                        condition, strategy, conf, Map.of(), methodology);
            }
        } catch (Exception e) {
            LOGGER.info("AI bot recommendations service not available. Using heuristic recommendation.");
        }

        return new BotStrategyRecommendation(
                "SIDEWAYS", "LIQUIDITY", new BigDecimal("0.7500"),
                Map.of("fallback", true), "heuristic_fallback");
    }

    public List<AiRepository.MarketPrediction> getRecentPredictions(int limit) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            return aiRepository.findRecentPredictions(conn, limit);
        }
    }

    public List<AiRepository.FraudAssessment> getRecentFraudAssessments(int limit) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            return aiRepository.findRecentFraudAssessments(conn, limit);
        }
    }
}
