package com.talentica.pocorderflow.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.talentica.pocorderflow.order.OrderService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class InventorySqsConsumer {

    private final SqsQueuePoller poller;
    private final ObjectMapper objectMapper;
    private final OrderService orderService;
    private final String queueUrl;

    public InventorySqsConsumer(
            SqsQueuePoller poller,
            ObjectMapper objectMapper,
            OrderService orderService,
            @Value("${orderflow.queues.inventory-url}") String queueUrl) {
        this.poller = poller;
        this.objectMapper = objectMapper;
        this.orderService = orderService;
        this.queueUrl = queueUrl;
    }

    @Scheduled(
            initialDelayString = "${orderflow.poll-initial-delay-ms:1000}",
            fixedDelayString = "${orderflow.poll-delay-ms:1000}")
    public void poll() {
        poller.poll(queueUrl, body -> {
            OrderEvent event = parse(body);
            orderService.markInventoryReserved(event.orderId());
        });
    }

    private OrderEvent parse(String body) {
        try {
            return objectMapper.readValue(body, OrderEvent.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid order event in inventory queue", exception);
        }
    }
}
