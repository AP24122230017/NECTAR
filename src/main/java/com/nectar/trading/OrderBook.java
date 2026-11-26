package com.nectar.trading;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public final class OrderBook {

    public record PriceLevel(
            BigDecimal price,
            BigDecimal quantity,
            int orderCount
    ) {}

    public record Depth(
            List<PriceLevel> bids,
            List<PriceLevel> asks
    ) {}

    // Bids: highest price first, then earliest sequence_number
    private final TreeSet<Order> bids = new TreeSet<>(
            Comparator.comparing(Order::limitPrice, Comparator.reverseOrder())
                    .thenComparing(Order::sequenceNumber)
    );

    // Asks: lowest price first, then earliest sequence_number
    private final TreeSet<Order> asks = new TreeSet<>(
            Comparator.comparing(Order::limitPrice)
                    .thenComparing(Order::sequenceNumber)
    );

    public synchronized void addOrder(Order order) {
        if (order.side() == Order.Side.BUY) {
            bids.add(order);
        } else {
            asks.add(order);
        }
    }

    public synchronized boolean removeOrder(long orderId) {
        boolean removed = bids.removeIf(o -> o.id() == orderId);
        if (!removed) {
            removed = asks.removeIf(o -> o.id() == orderId);
        }
        return removed;
    }

    public synchronized void updateOrderRemaining(long orderId, BigDecimal newRemaining) {
        Iterator<Order> bidIter = bids.iterator();
        while (bidIter.hasNext()) {
            Order o = bidIter.next();
            if (o.id() == orderId) {
                bidIter.remove();
                if (newRemaining.compareTo(BigDecimal.ZERO) > 0) {
                    bids.add(new Order(
                            o.id(), o.userId(), o.side(), o.type(), o.limitPrice(),
                            o.originalQuantity(), newRemaining, Order.OrderStatus.PARTIALLY_FILLED,
                            o.sequenceNumber(), o.createdAt()
                    ));
                }
                return;
            }
        }

        Iterator<Order> askIter = asks.iterator();
        while (askIter.hasNext()) {
            Order o = askIter.next();
            if (o.id() == orderId) {
                askIter.remove();
                if (newRemaining.compareTo(BigDecimal.ZERO) > 0) {
                    asks.add(new Order(
                            o.id(), o.userId(), o.side(), o.type(), o.limitPrice(),
                            o.originalQuantity(), newRemaining, Order.OrderStatus.PARTIALLY_FILLED,
                            o.sequenceNumber(), o.createdAt()
                    ));
                }
                return;
            }
        }
    }

    public synchronized Order getBestBid() {
        return bids.isEmpty() ? null : bids.first();
    }

    public synchronized Order getBestAsk() {
        return asks.isEmpty() ? null : asks.first();
    }

    /**
     * Returns the best opposing ask not owned by the incoming account.
     * This deliberately permits bot-to-bot matching while preventing self-trades.
     */
    public synchronized Order getBestAskExcludingUser(long userId) {
        for (Order order : asks) {
            if (order.userId() != userId) return order;
        }
        return null;
    }

    /**
     * Returns the best opposing bid not owned by the incoming account.
     * This deliberately permits bot-to-bot matching while preventing self-trades.
     */
    public synchronized Order getBestBidExcludingUser(long userId) {
        for (Order order : bids) {
            if (order.userId() != userId) return order;
        }
        return null;
    }

    /**
     * Compatibility method: returns the best ask excluding only the incoming
     * user's own orders. Bot-to-bot matching is permitted.
     */
    public synchronized Order getBestAskExcludingBots(
            long userId, boolean incomingUserIsBot, Set<Long> botUserIds
    ) {
        for (Order order : asks) {
            if (order.userId() == userId) continue;
            return order;
        }
        return null;
    }

    /**
     * Compatibility method: returns the best bid excluding only the incoming
     * user's own orders. Bot-to-bot matching is permitted.
     */
    public synchronized Order getBestBidExcludingBots(
            long userId, boolean incomingUserIsBot, Set<Long> botUserIds
    ) {
        for (Order order : bids) {
            if (order.userId() == userId) continue;
            return order;
        }
        return null;
    }

    public synchronized List<Order> getBidsList() {
        return new ArrayList<>(bids);
    }

    public synchronized List<Order> getAsksList() {
        return new ArrayList<>(asks);
    }

    public synchronized Depth getDepth(int depthLevels) {
        int max = Math.max(1, depthLevels);

        Map<BigDecimal, PriceLevelAggregator> bidLevels = new LinkedHashMap<>();
        for (Order o : bids) {
            bidLevels.computeIfAbsent(o.limitPrice(), p -> new PriceLevelAggregator(p))
                    .add(o.remainingQuantity());
            if (bidLevels.size() >= max) break;
        }

        Map<BigDecimal, PriceLevelAggregator> askLevels = new LinkedHashMap<>();
        for (Order o : asks) {
            askLevels.computeIfAbsent(o.limitPrice(), p -> new PriceLevelAggregator(p))
                    .add(o.remainingQuantity());
            if (askLevels.size() >= max) break;
        }

        List<PriceLevel> bidList = new ArrayList<>();
        for (PriceLevelAggregator agg : bidLevels.values()) {
            bidList.add(agg.toPriceLevel());
        }

        List<PriceLevel> askList = new ArrayList<>();
        for (PriceLevelAggregator agg : askLevels.values()) {
            askList.add(agg.toPriceLevel());
        }

        return new Depth(bidList, askList);
    }

    private static class PriceLevelAggregator {
        final BigDecimal price;
        BigDecimal quantity = BigDecimal.ZERO;
        int count = 0;

        PriceLevelAggregator(BigDecimal price) {
            this.price = price;
        }

        void add(BigDecimal qty) {
            this.quantity = this.quantity.add(qty);
            this.count++;
        }

        PriceLevel toPriceLevel() {
            return new PriceLevel(price, quantity, count);
        }
    }

    public synchronized void clear() {
        bids.clear();
        asks.clear();
    }
}
