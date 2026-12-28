package com.talentica.pocorderflow.persistence;

import com.talentica.pocorderflow.order.Order;
import com.talentica.pocorderflow.order.OrderItem;
import com.talentica.pocorderflow.order.OrderStatus;
import com.talentica.pocorderflow.order.OrderStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class DynamoDbOrderStore implements OrderStore {

    private final DynamoDbClient dynamoDbClient;
    private final String tableName;

    public DynamoDbOrderStore(
            DynamoDbClient dynamoDbClient,
            @Value("${orderflow.dynamodb.table-name:orders}") String tableName) {
        this.dynamoDbClient = dynamoDbClient;
        this.tableName = tableName;
    }

    @Override
    public Optional<Order> findById(String orderId) {
        Map<String, AttributeValue> key = Map.of("orderId", string(orderId));
        Map<String, AttributeValue> item = dynamoDbClient.getItem(GetItemRequest.builder()
                .tableName(tableName)
                .key(key)
                .consistentRead(true)
                .build()).item();
        return item.isEmpty() ? Optional.empty() : Optional.of(toOrder(item));
    }

    @Override
    public boolean createIfAbsent(Order order) {
        try {
            dynamoDbClient.putItem(PutItemRequest.builder()
                    .tableName(tableName)
                    .item(toItem(order))
                    .conditionExpression("attribute_not_exists(#orderId)")
                    .expressionAttributeNames(Map.of("#orderId", "orderId"))
                    .build());
            return true;
        } catch (ConditionalCheckFailedException alreadyExists) {
            return false;
        }
    }

    @Override
    public void updateStatus(String orderId, OrderStatus status) {
        dynamoDbClient.updateItem(UpdateItemRequest.builder()
                .tableName(tableName)
                .key(Map.of("orderId", string(orderId)))
                .updateExpression("SET #status = :status")
                .conditionExpression("attribute_exists(#orderId)")
                .expressionAttributeNames(Map.of("#status", "status", "#orderId", "orderId"))
                .expressionAttributeValues(Map.of(":status", string(status.name())))
                .build());
    }

    private static Map<String, AttributeValue> toItem(Order order) {
        List<AttributeValue> items = order.items().stream()
                .map(item -> AttributeValue.builder().m(Map.of(
                        "sku", string(item.sku()),
                        "quantity", number(item.quantity()),
                        "unitPrice", string(item.unitPrice().toPlainString()))).build())
                .toList();
        Map<String, AttributeValue> attributes = new HashMap<>();
        attributes.put("orderId", string(order.orderId()));
        attributes.put("requestHash", string(order.requestHash()));
        attributes.put("customerId", string(order.customerId()));
        attributes.put("items", AttributeValue.builder().l(items).build());
        attributes.put("total", string(order.total().toPlainString()));
        attributes.put("status", string(order.status().name()));
        attributes.put("createdAt", string(order.createdAt().toString()));
        return attributes;
    }

    private static Order toOrder(Map<String, AttributeValue> item) {
        List<OrderItem> items = item.get("items").l().stream()
                .map(attribute -> attribute.m())
                .map(attributes -> new OrderItem(
                        attributes.get("sku").s(),
                        Integer.parseInt(attributes.get("quantity").n()),
                        new BigDecimal(attributes.get("unitPrice").s())))
                .toList();
        return new Order(
                item.get("orderId").s(),
                item.get("requestHash").s(),
                item.get("customerId").s(),
                items,
                new BigDecimal(item.get("total").s()),
                OrderStatus.valueOf(item.get("status").s()),
                Instant.parse(item.get("createdAt").s()));
    }

    private static AttributeValue string(String value) {
        return AttributeValue.builder().s(value).build();
    }

    private static AttributeValue number(int value) {
        return AttributeValue.builder().n(Integer.toString(value)).build();
    }
}
