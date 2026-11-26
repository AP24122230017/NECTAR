package com.nectar.ai;

import com.nectar.persistence.DatabaseManager;
import com.nectar.testutil.TestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "NECTAR_TEST_DB_URL", matches = ".+")
class AiServiceIntegrationTest {

    private static DatabaseManager databaseManager;
    private static AiService aiService;

    @BeforeAll
    static void setUp() {
        databaseManager = TestDatabase.createManager();
        aiService = new AiService(databaseManager);
    }

    @AfterAll
    static void tearDown() {
        if (databaseManager != null) {
            databaseManager.close();
        }
    }

    @Test
    void shouldProduceMarketIntelligenceAndHandleGracefulFallback() {
        List<BigDecimal> prices = List.of(
                new BigDecimal("1000.00"),
                new BigDecimal("1020.00"),
                new BigDecimal("1045.00"),
                new BigDecimal("1060.00")
        );

        AiService.MarketIntelligence intel = aiService.getMarketIntelligence(
                "CHIX/INR", new BigDecimal("1060.00"), prices
        );

        assertNotNull(intel);
        assertEquals("CHIX/INR", intel.symbol());
        assertTrue(List.of("BULLISH", "BEARISH", "SIDEWAYS").contains(intel.direction()));
        assertTrue(intel.confidence().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(intel.predictedPrice().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(intel.methodology().startsWith("heuristic"));
    }

    @Test
    void shouldDetectFraudOnHighRiskProfile() {
        AiService.FraudEvaluation normalEval = aiService.evaluateFraud(
                10L, "P2P_TRANSFER", new BigDecimal("10.00"), 1, new BigDecimal("10.00")
        );
        assertNotNull(normalEval);
        assertFalse(normalEval.flagged());
        assertEquals("LOW", normalEval.riskLevel());

        AiService.FraudEvaluation highRiskEval = aiService.evaluateFraud(
                11L, "P2P_TRANSFER", new BigDecimal("750.00"), 18, new BigDecimal("1500.00")
        );
        assertNotNull(highRiskEval);
        assertTrue(highRiskEval.flagged());
        assertTrue(List.of("HIGH", "CRITICAL").contains(highRiskEval.riskLevel()));
        assertFalse(highRiskEval.detectedPatterns().isEmpty());
        assertTrue(highRiskEval.methodology().startsWith("heuristic"));
    }

    @Test
    void shouldProduceBotStrategyRecommendation() {
        AiService.BotStrategyRecommendation rec = aiService.getBotRecommendation(
                new BigDecimal("1000.00"), new BigDecimal("0.04"), new BigDecimal("0.01"), 5
        );
        assertNotNull(rec);
        assertTrue(List.of("LIQUIDITY", "MOMENTUM", "CONTRARIAN", "OPPORTUNISTIC").contains(rec.recommendedStrategy()));
        assertTrue(rec.methodology().startsWith("heuristic"));
    }
}
