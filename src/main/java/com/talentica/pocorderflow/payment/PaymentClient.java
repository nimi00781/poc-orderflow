package com.talentica.pocorderflow.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;

@Component
public class PaymentClient {

    private final RestClient restClient;

    public PaymentClient(RestClient.Builder builder, @Value("${payment.base-url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    public void authorize(String orderId, String customerId, BigDecimal amount) {
        restClient.post()
                .uri("/payments")
                .header("Idempotency-Key", orderId)
                .body(new PaymentAuthorizationRequest(orderId, customerId, amount))
                .retrieve()
                .toBodilessEntity();
    }

    public record PaymentAuthorizationRequest(String orderId, String customerId, BigDecimal amount) {
    }
}
