# ADR 0001: Event-driven order processing

- Status: Accepted
- Date: 2026-12-28

## Context

The POC needs an authenticated order API, durable order status, and independently consumable inventory and notification work. API retries must not create duplicate orders or charge payments more than once.

## Decision

- The Spring Boot API verifies bearer JWTs against a configured issuer and JWK set.
- The order is stored in DynamoDB using a SHA-256 digest of the required `Idempotency-Key` as its stable key. The request fingerprint is stored with it; reusing a key for a different request returns HTTP 409.
- The API calls the payment REST service with the order ID as its idempotency key, then publishes an order event to SNS.
- SNS fans out raw event messages to dedicated inventory and notification SQS queues. Consumers acknowledge a message only after successful processing.
- DynamoDB is authoritative for order state. A short-lived in-process Caffeine cache accelerates reads and is evicted by the inventory status update.
- LocalStack and WireMock provide local AWS service and payment-service stand-ins; Testcontainers exercises AWS integration in tests.

## Consequences

SNS and SQS provide at-least-once delivery. Inventory state updates are repeat-safe; the notification consumer is currently a logging stub and must use durable deduplication before it is replaced with an external notification side effect. A failure after payment authorization but before publish is recoverable by retrying the same create request; publishing can be repeated, so consumers must remain idempotent. Production deployments must configure the JWT issuer/JWK URI and provision AWS resources and least-privilege IAM policies.
