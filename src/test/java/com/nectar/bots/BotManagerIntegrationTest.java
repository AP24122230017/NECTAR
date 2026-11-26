
package com.nectar.bots;

import com.nectar.persistence.DatabaseManager;
import com.nectar.trading.TradingService;
import com.nectar.testutil.TestDatabase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "NECTAR_TEST_DB_URL", matches = ".+")
class BotManagerIntegrationTest {

    private static DatabaseManager databaseManager;
    private static TradingService tradingService;
    private static BotManager botManager;

    @BeforeAll
    static void setUp() {
        databaseManager = TestDatabase.createManager();
        tradingService = new TradingService(databaseManager);
        botManager = new BotManager(databaseManager, tradingService);
    }

    @AfterAll
    static void tearDown() {
        try {
            if (botManager != null) {
                botManager.stop();
            }

            if (botManager != null && tradingService != null) {
                try (Connection conn = databaseManager.getConnection()) {
                    List<BotRepository.BotAccount> bots =
                            botManager.getBotRepository().findAllBots(conn);

                    for (BotRepository.BotAccount bot : bots) {
                        var openOrders =
                                tradingService.getUserOpenOrders(bot.userId());

                        for (var order : openOrders) {
                            try {
                                tradingService.cancelOrder(
                                        bot.userId(), order.id());
                            } catch (Exception e) {
                                throw new RuntimeException(
                                        "Failed to cancel bot order: "
                                                + order.id(), e);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("Bot test cleanup failed", e);
        } finally {
            if (databaseManager != null) {
                databaseManager.close();
            }
        }
    }

    @Test
    void shouldInitializeAllFourBotsAndRunCycle() throws Exception {
        try (Connection conn = databaseManager.getConnection()) {
            List<BotRepository.BotAccount> bots =
                    botManager.getBotRepository().findAllBots(conn);

            assertEquals(4, bots.size(),
                    "Must have exactly 4 bots: Momentum, Contrarian, Liquidity, Opportunistic");

            boolean hasMomentum = bots.stream()
                    .anyMatch(b -> "MOMENTUM".equals(b.strategy()));
            boolean hasContrarian = bots.stream()
                    .anyMatch(b -> "CONTRARIAN".equals(b.strategy()));
            boolean hasLiquidity = bots.stream()
                    .anyMatch(b -> "LIQUIDITY".equals(b.strategy()));
            boolean hasOpportunistic = bots.stream()
                    .anyMatch(b -> "OPPORTUNISTIC".equals(b.strategy()));

            assertTrue(hasMomentum);
            assertTrue(hasContrarian);
            assertTrue(hasLiquidity);
            assertTrue(hasOpportunistic);
        }

        // Run one bot cycle manually
        assertDoesNotThrow(() -> botManager.runBotCycle());

        // Verify order book has liquidity from liquidity bot
        var depth = tradingService.getOrderBookDepth(5);
        assertNotNull(depth);
    }
}
