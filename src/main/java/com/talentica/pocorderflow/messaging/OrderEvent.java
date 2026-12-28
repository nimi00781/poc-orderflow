package com.talentica.pocorderflow.messaging;

import com.talentica.pocorderflow.order.Order;
import com.talentica.pocorderflow.order.OrderItem;
import com.talentica.pocorderflow.order.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderEvent(
        String eventId,
        String orderId,
        String customerId,
        List<OrderItem> items,
        BigDecimal total,
        OrderStatus status,
        Instant createdAt) {

    public static OrderEvent from(Order order) {
        return new OrderEvent(order.orderId(), order.orderId(), order.customerId(), order.items(), order.total(),
                order.status(), order.createdAt());
    }
}
