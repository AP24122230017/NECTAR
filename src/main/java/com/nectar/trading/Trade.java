package com.nectar.trading;

import java.math.BigDecimal;
import java.time.Instant;

public record Trade(
        long id,
        long buyOrderId,
        long sellOrderId,
        long buyerUserId,
        long sellerUserId,
        BigDecimal executionPrice,
        BigDecimal quantity,
        Instant executedAt
) {}
