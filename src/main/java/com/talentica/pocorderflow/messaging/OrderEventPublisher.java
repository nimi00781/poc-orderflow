package com.talentica.pocorderflow.messaging;

public interface OrderEventPublisher {

    void publish(OrderEvent event);
}
