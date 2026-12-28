package com.talentica.pocorderflow.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderResponse(
        String orderId,
        String customerId,
        List<OrderItem> items,
        BigDecimal total,
        OrderStatus status,
        Instant createdAt) {

    public static OrderResponse from(Order order) {
        return new OrderResponse(order.orderId(), order.customerId(), order.items(), order.total(),
                order.status(), order.createdAt());
    }
}
