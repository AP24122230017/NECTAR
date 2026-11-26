package com.nectar.trading;

import java.math.BigDecimal;
import java.time.Instant;

public record Order(
        long id,
        long userId,
        Side side,
        OrderType type,
        BigDecimal limitPrice,
        BigDecimal originalQuantity,
        BigDecimal remainingQuantity,
        OrderStatus status,
        long sequenceNumber,
        Instant createdAt
) {
    public enum Side {
        BUY, SELL
    }

    public enum OrderType {
        LIMIT, MARKET
    }

    public enum OrderStatus {
        OPEN, PARTIALLY_FILLED, FILLED, CANCELLED, REJECTED
    }

    public boolean isOpen() {
        return status == OrderStatus.OPEN || status == OrderStatus.PARTIALLY_FILLED;
    }
}
