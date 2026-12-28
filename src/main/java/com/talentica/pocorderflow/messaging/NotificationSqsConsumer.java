package com.talentica.pocorderflow.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class NotificationSqsConsumer {

    private static final Logger logger = LoggerFactory.getLogger(NotificationSqsConsumer.class);
    private final SqsQueuePoller poller;
    private final ObjectMapper objectMapper;
    private final String queueUrl;

    public NotificationSqsConsumer(
            SqsQueuePoller poller,
            ObjectMapper objectMapper,
            @Value("${orderflow.queues.notification-url}") String queueUrl) {
        this.poller = poller;
        this.objectMapper = objectMapper;
        this.queueUrl = queueUrl;
    }

    @Scheduled(
            initialDelayString = "${orderflow.poll-initial-delay-ms:1000}",
            fixedDelayString = "${orderflow.poll-delay-ms:1000}")
    public void poll() {
        poller.poll(queueUrl, body -> {
            OrderEvent event = parse(body);
            logger.info("Notification requested for order {} and customer {}",
                    event.orderId(), event.customerId());
        });
    }

    private OrderEvent parse(String body) {
        try {
            return objectMapper.readValue(body, OrderEvent.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid order event in notification queue", exception);
        }
    }
}
