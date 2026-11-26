package com.nectar.trading;

import com.nectar.persistence.DatabaseManager;
import com.nectar.repositories.WalletRepository;
import com.nectar.services.WalletService;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public final class TradingService {

    private final DatabaseManager databaseManager;
    private final MatchingEngine matchingEngine;
    private final OrderRepository orderRepository;
    private final WalletService walletService;

    public record Portfolio(
            long userId,
            BigDecimal availableINR,
            BigDecimal reservedINR,
            BigDecimal totalINR,
            BigDecimal availableCHIX,
            BigDecimal reservedCHIX,
            BigDecimal totalCHIX,
            BigDecimal chixPriceINR,
            BigDecimal chixValueINR,
            BigDecimal totalPortfolioValueINR
    ) {}

    public TradingService(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.matchingEngine = new MatchingEngine(databaseManager);
        this.orderRepository = new OrderRepository();
        this.walletService = new WalletService(databaseManager);
    }

    public MatchingEngine.ExecutionResult placeOrder(
            long userId,
            Order.Side side,
            Order.OrderType type,
            BigDecimal limitPrice,
            BigDecimal quantity
    ) throws SQLException {
        return matchingEngine.submitOrder(userId, side, type, limitPrice, quantity);
    }

    public Order cancelOrder(long userId, long orderId) throws SQLException {
        return matchingEngine.cancelOrder(userId, orderId);
    }

    public OrderBook.Depth getOrderBookDepth(int levels) {
        return matchingEngine.getOrderBook().getDepth(levels);
    }

    public List<Trade> getRecentTrades(int limit) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            return orderRepository.findRecentTrades(conn, limit);
        }
    }

    public List<Order> getUserOpenOrders(long userId) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            return orderRepository.findOpenOrdersByUserId(conn, userId);
        }
    }

    public List<Order> getUserOrderHistory(long userId, int limit) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            return orderRepository.findOrdersByUserId(conn, userId, limit);
        }
    }

    public List<Trade> getUserTradeHistory(long userId, int limit) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            return orderRepository.findTradesByUserId(conn, userId, limit);
        }
    }

    public OrderRepository.Ticker getTicker() throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            return orderRepository.get24hTicker(conn);
        }
    }

    public Portfolio getPortfolio(long userId) throws SQLException {
        try (Connection conn = databaseManager.getConnection()) {
            WalletRepository.Wallet wallet = walletService.getWallet(userId);
            OrderRepository.Ticker ticker = orderRepository.get24hTicker(conn);

            BigDecimal totalInr = wallet.availableINR().add(wallet.reservedINR());
            BigDecimal totalChix = wallet.availableCHIX().add(wallet.reservedCHIX());
            BigDecimal chixPrice = ticker.lastPrice();
            BigDecimal chixValInr = totalChix.multiply(chixPrice);
            BigDecimal totalPortfolioVal = totalInr.add(chixValInr);

            return new Portfolio(
                    userId,
                    wallet.availableINR(),
                    wallet.reservedINR(),
                    totalInr,
                    wallet.availableCHIX(),
                    wallet.reservedCHIX(),
                    totalChix,
                    chixPrice,
                    chixValInr,
                    totalPortfolioVal
            );
        }
    }

    public MatchingEngine getMatchingEngine() {
        return matchingEngine;
    }
}
