package com.nectar;

import com.nectar.ai.AiService;
import com.nectar.bots.BotManager;
import com.nectar.config.AppConfig;
import com.nectar.config.DatabaseConfig;
import com.nectar.controllers.AdminController;
import com.nectar.controllers.AiController;
import com.nectar.controllers.AuthController;
import com.nectar.controllers.HealthController;
import com.nectar.controllers.NotificationController;
import com.nectar.controllers.StaticFileController;
import com.nectar.controllers.TradingController;
import com.nectar.controllers.TransferController;
import com.nectar.controllers.WalletController;
import com.nectar.persistence.DatabaseManager;
import com.nectar.persistence.DatabaseSeeder;
import com.nectar.repositories.NotificationRepository;
import com.nectar.services.AuthService;
import com.nectar.services.NotificationService;
import com.nectar.services.TransferService;
import com.nectar.trading.TradingService;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.LogManager;
import java.util.logging.Logger;

public class NectarApplication {

    private static final Logger LOGGER =
            Logger.getLogger(NectarApplication.class.getName());

    public static void main(String[] args) throws IOException {

        loadLoggingConfiguration();

        String host = AppConfig.getServerHost();
        int port = AppConfig.getServerPort();
        int workerThreads = AppConfig.getWorkerThreads();

        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Invalid server port");
        }

        if (workerThreads < 1) {
            throw new IllegalArgumentException(
                    "Worker threads must be at least 1"
            );
        }

        // Initialize database connection pool.
        LOGGER.info("Initializing NECTAR database connection pool...");

        DatabaseManager databaseManager =
                new DatabaseManager(new DatabaseConfig());

        if (!databaseManager.isHealthy()) {
            databaseManager.close();

            throw new IllegalStateException(
                    "Could not connect to NECTAR database"
            );
        }

        LOGGER.info("Database connection pool established successfully.");

        // Seed default administrator if missing
        DatabaseSeeder.seedAdminIfMissing(databaseManager);

        // Initialize core application services
        AuthService authService = new AuthService(databaseManager);
        NotificationRepository notificationRepository = new NotificationRepository();
        NotificationService notificationService = new NotificationService(databaseManager, notificationRepository);
        TradingService tradingService = new TradingService(databaseManager);
        TransferService transferService = new TransferService(databaseManager);
        AiService aiService = new AiService(databaseManager);
        BotManager botManager = new BotManager(databaseManager, tradingService);

        // Start background trading bots
        botManager.start();

        // Create HTTP server.
        HttpServer server = HttpServer.create(
                new InetSocketAddress(host, port),
                0
        );

        ExecutorService executor =
                Executors.newFixedThreadPool(workerThreads);

        // Register HTTP API controllers
        server.createContext("/health", new HealthController());
        server.createContext("/api/auth", new AuthController(authService));
        server.createContext("/api/notifications", new NotificationController(authService, notificationService));
        server.createContext("/api/wallet", new WalletController(authService, databaseManager));

        TradingController tradingController = new TradingController(authService, tradingService);
        server.createContext("/api/orders", tradingController);
        server.createContext("/api/market", tradingController);
        server.createContext("/api/portfolio", tradingController);

        TransferController transferController = new TransferController(authService, transferService);
        server.createContext("/api/transfers", transferController);
        server.createContext("/api/security", transferController);

        server.createContext("/api/ai", new AiController(authService, aiService, tradingService));
        server.createContext("/api/admin", new AdminController(authService, databaseManager, tradingService, botManager));

        // Register Static UI Frontend Controller (root context '/')
        server.createContext("/", new StaticFileController());

        server.setExecutor(executor);

        // Graceful shutdown hook.
        Runtime.getRuntime().addShutdownHook(
                new Thread(() -> {
                    LOGGER.info("Shutting down NECTAR server...");

                    botManager.stop();
                    server.stop(1);
                    executor.shutdown();
                    databaseManager.close();

                    LOGGER.info("NECTAR server stopped cleanly.");
                })
        );

        server.start();

        LOGGER.info("==================================================");
        LOGGER.info("         NECTAR 2.0 EXCHANGE SERVER STARTED       ");
        LOGGER.info("==================================================");
        LOGGER.info("Application   : " + AppConfig.getAppName() + " v" + AppConfig.getAppVersion());
        LOGGER.info("Frontend Web  : http://" + host + ":" + port + "/");
        LOGGER.info("Health Check  : http://" + host + ":" + port + "/health");
        LOGGER.info("Authentication: http://" + host + ":" + port + "/api/auth");
        LOGGER.info("Trading API   : http://" + host + ":" + port + "/api/orders");
        LOGGER.info("P2P Transfers : http://" + host + ":" + port + "/api/transfers");
        LOGGER.info("AI Insights   : http://" + host + ":" + port + "/api/ai/market-intelligence");
        LOGGER.info("Admin Console : http://" + host + ":" + port + "/api/admin");
        LOGGER.info("Worker Threads: " + workerThreads);
        LOGGER.info("Automated Bots: 4 strategies active (10s cycle)");
        LOGGER.info("==================================================");
    }

    private static void loadLoggingConfiguration() {

        try (InputStream input = NectarApplication.class
                .getClassLoader()
                .getResourceAsStream("logging.properties")) {

            if (input != null) {
                LogManager.getLogManager().readConfiguration(input);
            }

        } catch (IOException e) {

            System.err.println(
                    "Could not load logging configuration: "
                            + e.getMessage()
            );
        }
    }
}

