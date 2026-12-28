package com.talentica.pocorderflow.order;

import com.talentica.pocorderflow.messaging.OrderEventPublisher;
import com.talentica.pocorderflow.payment.PaymentClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTests {

    @Mock
    private OrderStore orderStore;

    @Mock
    private PaymentClient paymentClient;

    @Mock
    private OrderEventPublisher eventPublisher;

    @InjectMocks
    private OrderService orderService;

    @Test
    void createsOrderAndStartsPaymentAndEventFlow() {
        when(orderStore.createIfAbsent(any())).thenReturn(true);

        Order result = orderService.create("request-1", request());

        assertEquals(OrderStatus.PAYMENT_AUTHORIZED, result.status());
        assertEquals(new BigDecimal("25.00"), result.total());
        verify(paymentClient).authorize(result.orderId(), "customer-7", new BigDecimal("25.00"));
        verify(orderStore).updateStatus(result.orderId(), OrderStatus.PAYMENT_AUTHORIZED);
        verify(eventPublisher).publish(any());
        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        verify(orderStore).createIfAbsent(orderCaptor.capture());
        assertEquals(OrderStatus.CREATED, orderCaptor.getValue().status());
    }

    @Test
    void replaysSameKeyAndRequestWithoutChargingAgain() {
        Order existing = order("request-1", OrderStatus.PAYMENT_AUTHORIZED);
        when(orderStore.createIfAbsent(any())).thenReturn(false);
        when(orderStore.findById(existing.orderId())).thenReturn(Optional.of(existing));

        Order replay = orderService.create("request-1", request());

        assertEquals(existing.orderId(), replay.orderId());
        verify(paymentClient, never()).authorize(any(), any(), any());
        verify(eventPublisher).publish(any());
    }

    @Test
    void rejectsReuseOfKeyForDifferentRequest() {
        Order existing = order("request-1", OrderStatus.PAYMENT_AUTHORIZED);
        CreateOrderRequest changed = new CreateOrderRequest("customer-7",
                List.of(new CreateOrderItemRequest("SKU-2", 1, new BigDecimal("25.00"))));
        when(orderStore.createIfAbsent(any())).thenReturn(false);
        when(orderStore.findById(existing.orderId())).thenReturn(Optional.of(existing));

        assertThrows(IdempotencyConflictException.class, () -> orderService.create("request-1", changed));
        verify(paymentClient, never()).authorize(any(), any(), any());
        verify(eventPublisher, never()).publish(any());
    }

    @Test
    void retriesAnOrderWhosePaymentWasNotCompleted() {
        Order existing = order("request-1", OrderStatus.CREATED);
        when(orderStore.createIfAbsent(any())).thenReturn(false);
        when(orderStore.findById(existing.orderId())).thenReturn(Optional.of(existing));

        Order result = orderService.create("request-1", request());

        assertEquals(OrderStatus.PAYMENT_AUTHORIZED, result.status());
        verify(paymentClient).authorize(existing.orderId(), existing.customerId(), existing.total());
        verify(eventPublisher).publish(any());
    }

    @Test
    void failsIfConditionalCreateReportsConflictButOrderCannotBeRead() {
        when(orderStore.createIfAbsent(any())).thenReturn(false);

        assertThrows(IllegalStateException.class, () -> orderService.create("request-1", request()));
    }

    @Test
    void hashesKeysAndRequestsDeterministically() {
        when(orderStore.createIfAbsent(any())).thenReturn(true);
        Order first = orderService.create("request-1", request());
        Order second = orderService.create("request-2", request());

        assertNotEquals(first.orderId(), second.orderId());
        verify(orderStore, org.mockito.Mockito.times(2)).createIfAbsent(any());
    }

    @Test
    void readsOrderOrRaisesNotFound() {
        Order existing = order("request-1", OrderStatus.PAYMENT_AUTHORIZED);
        when(orderStore.findById("present")).thenReturn(Optional.of(existing));
        when(orderStore.findById("missing")).thenReturn(Optional.empty());

        assertEquals(existing, orderService.get("present"));
        assertThrows(OrderNotFoundException.class, () -> orderService.get("missing"));
    }

    @Test
    void reservesInventoryOnlyForPaymentAuthorizedOrders() {
        Order authorized = order("request-1", OrderStatus.PAYMENT_AUTHORIZED);
        Order alreadyReserved = order("request-2", OrderStatus.INVENTORY_RESERVED);
        when(orderStore.findById("authorized")).thenReturn(Optional.of(authorized));
        when(orderStore.findById("reserved")).thenReturn(Optional.of(alreadyReserved));
        when(orderStore.findById("missing")).thenReturn(Optional.empty());

        orderService.markInventoryReserved("authorized");
        orderService.markInventoryReserved("reserved");
        orderService.markInventoryReserved("missing");

        verify(orderStore).updateStatus("authorized", OrderStatus.INVENTORY_RESERVED);
        verify(orderStore, never()).updateStatus("reserved", OrderStatus.INVENTORY_RESERVED);
        verify(orderStore, never()).updateStatus("missing", OrderStatus.INVENTORY_RESERVED);
    }

    private static CreateOrderRequest request() {
        return new CreateOrderRequest("customer-7",
                List.of(new CreateOrderItemRequest("SKU-1", 2, new BigDecimal("12.50"))));
    }

    private static Order order(String key, OrderStatus status) {
        CreateOrderItemRequest item = request().items().get(0);
        OrderItem orderItem = new OrderItem(item.sku(), item.quantity(), item.unitPrice());
        return new Order(OrderServiceTestKey.hash(key), OrderServiceTestKey.requestHash(),
                "customer-7", List.of(orderItem), new BigDecimal("25.00"), status, Instant.parse("2026-01-01T00:00:00Z"));
    }

    private static final class OrderServiceTestKey {
        private static String requestHash() {
            return hash("10:customer-75:SKU-11:24:12.5");
        }

        private static String hash(String value) {
            try {
                byte[] bytes = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                return java.util.HexFormat.of().formatHex(bytes);
            } catch (java.security.NoSuchAlgorithmException exception) {
                throw new IllegalStateException(exception);
            }
        }
    }
}
