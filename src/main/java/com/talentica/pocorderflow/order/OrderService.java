package com.talentica.pocorderflow.order;

import com.talentica.pocorderflow.messaging.OrderEvent;
import com.talentica.pocorderflow.messaging.OrderEventPublisher;
import com.talentica.pocorderflow.payment.PaymentClient;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

@Service
public class OrderService {

    private final OrderStore orderStore;
    private final PaymentClient paymentClient;
    private final OrderEventPublisher eventPublisher;

    public OrderService(OrderStore orderStore, PaymentClient paymentClient, OrderEventPublisher eventPublisher) {
        this.orderStore = orderStore;
        this.paymentClient = paymentClient;
        this.eventPublisher = eventPublisher;
    }

    public Order create(String idempotencyKey, CreateOrderRequest request) {
        String orderId = hash(idempotencyKey);
        String requestHash = hashRequest(request);
        List<OrderItem> items = request.items().stream()
                .map(item -> new OrderItem(item.sku(), item.quantity(), item.unitPrice()))
                .toList();
        Order candidate = new Order(orderId, requestHash, request.customerId(), items,
                items.stream().map(OrderItem::subtotal).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add),
                OrderStatus.CREATED, Instant.now());

        if (!orderStore.createIfAbsent(candidate)) {
            candidate = orderStore.findById(orderId).orElseThrow(() ->
                    new IllegalStateException("Order disappeared after an idempotency-key collision"));
            if (!candidate.requestHash().equals(requestHash)) {
                throw new IdempotencyConflictException("Idempotency-Key was already used with a different request");
            }
        }

        if (candidate.status() == OrderStatus.CREATED) {
            paymentClient.authorize(candidate.orderId(), candidate.customerId(), candidate.total());
            orderStore.updateStatus(candidate.orderId(), OrderStatus.PAYMENT_AUTHORIZED);
            candidate = candidate.withStatus(OrderStatus.PAYMENT_AUTHORIZED);
        }

        if (candidate.status() == OrderStatus.PAYMENT_AUTHORIZED) {
            eventPublisher.publish(OrderEvent.from(candidate));
        }

        return candidate;
    }

    @Cacheable(cacheNames = "orders", key = "#orderId")
    public Order get(String orderId) {
        return orderStore.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    @CacheEvict(cacheNames = "orders", key = "#orderId")
    public void markInventoryReserved(String orderId) {
        Optional<Order> order = orderStore.findById(orderId);
        if (order.isPresent() && order.get().status() == OrderStatus.PAYMENT_AUTHORIZED) {
            orderStore.updateStatus(orderId, OrderStatus.INVENTORY_RESERVED);
        }
    }

    private static String hash(String value) {
        return digest(value);
    }

    private static String hashRequest(CreateOrderRequest request) {
        StringBuilder canonical = new StringBuilder();
        append(canonical, request.customerId());
        request.items().forEach(item -> {
            append(canonical, item.sku());
            append(canonical, Integer.toString(item.quantity()));
            append(canonical, item.unitPrice().stripTrailingZeros().toPlainString());
        });
        return digest(canonical.toString());
    }

    private static void append(StringBuilder target, String value) {
        target.append(value.length()).append(':').append(value);
    }

    private static String digest(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
