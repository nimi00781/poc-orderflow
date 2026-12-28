# Orderflow POC

Java 21 / Spring Boot REST API with JWT resource-server security, DynamoDB order status, idempotent order creation, and Caffeine-cached reads. The API authorizes payment through a configurable REST service and publishes order events to SNS. SNS fans out to separate SQS inventory and notification consumers.

## Local dependencies

Start LocalStack (DynamoDB, SNS, SQS) and the WireMock payment REST stub:

```shell
docker compose up -d
```

LocalStack initializes the `orders` table, `order-events` topic, and both subscribed queues. WireMock listens on `http://localhost:8090/payments`.

Configure `JWT_ISSUER` and `JWT_JWK_SET_URI` for an issuer that provides tokens, then start the app:

```shell
mvn spring-boot:run
```

All order endpoints require a valid bearer JWT. Create an order with a unique idempotency key:

```shell
curl -X POST http://localhost:8080/api/orders \
  -H "Authorization: Bearer <JWT>" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: checkout-123" \
  -d '{"customerId":"customer-7","items":[{"sku":"SKU-1","quantity":2,"unitPrice":12.50}]}'
```

Repeated requests with the same key and body return the same order. Reusing the key with a different body returns HTTP 409. Read status with `GET /api/orders/{orderId}`. The inventory consumer advances the state to `INVENTORY_RESERVED`; the notification consumer currently logs the notification request.

Override defaults with environment variables when connecting to deployed AWS services, a real payment endpoint, or an identity provider. See [ADR 0001](docs/adr/0001-event-driven-order-processing.md) for the architecture and delivery guarantees.

## Tests

Run unit tests and the Testcontainers/LocalStack integration test:

```shell
mvn verify
```

The integration test is skipped when Docker is unavailable. JaCoCo enforces at least 80% line coverage for `OrderService`.
