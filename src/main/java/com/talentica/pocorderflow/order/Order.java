package com.talentica.pocorderflow.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record Order(
        String orderId,
        String requestHash,
        String customerId,
        List<OrderItem> items,
        BigDecimal total,
        OrderStatus status,
        Instant createdAt) {

    public Order {
        items = List.copyOf(items);
    }

    public Order withStatus(OrderStatus nextStatus) {
        return new Order(orderId, requestHash, customerId, items, total, nextStatus, createdAt);
    }
}
