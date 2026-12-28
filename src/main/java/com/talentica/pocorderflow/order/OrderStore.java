package com.talentica.pocorderflow.order;

import java.util.Optional;

public interface OrderStore {

    Optional<Order> findById(String orderId);

    boolean createIfAbsent(Order order);

    void updateStatus(String orderId, OrderStatus status);
}
