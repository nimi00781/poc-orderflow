#!/bin/bash
set -euo pipefail

TABLE=orders
TOPIC=order-events
INVENTORY_QUEUE=order-inventory
NOTIFICATION_QUEUE=order-notifications

awslocal dynamodb create-table \
  --table-name "$TABLE" \
  --attribute-definitions AttributeName=orderId,AttributeType=S \
  --key-schema AttributeName=orderId,KeyType=HASH \
  --billing-mode PAY_PER_REQUEST

TOPIC_ARN=$(awslocal sns create-topic --name "$TOPIC" --query TopicArn --output text)
INVENTORY_URL=$(awslocal sqs create-queue --queue-name "$INVENTORY_QUEUE" --query QueueUrl --output text)
NOTIFICATION_URL=$(awslocal sqs create-queue --queue-name "$NOTIFICATION_QUEUE" --query QueueUrl --output text)
INVENTORY_ARN=$(awslocal sqs get-queue-attributes --queue-url "$INVENTORY_URL" \
  --attribute-names QueueArn --query 'Attributes.QueueArn' --output text)
NOTIFICATION_ARN=$(awslocal sqs get-queue-attributes --queue-url "$NOTIFICATION_URL" \
  --attribute-names QueueArn --query 'Attributes.QueueArn' --output text)

for QUEUE_ARN in "$INVENTORY_ARN" "$NOTIFICATION_ARN"; do
  POLICY=$(printf '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"Service":"sns.amazonaws.com"},"Action":"sqs:SendMessage","Resource":"%s","Condition":{"ArnEquals":{"aws:SourceArn":"%s"}}}]}' \
    "$QUEUE_ARN" "$TOPIC_ARN")
  if [ "$QUEUE_ARN" = "$INVENTORY_ARN" ]; then
    QUEUE_URL=$INVENTORY_URL
  else
    QUEUE_URL=$NOTIFICATION_URL
  fi
  QUEUE_ATTRIBUTES=$(printf '%s' "$POLICY" | python -c \
    'import json, sys; print(json.dumps({"Policy": sys.stdin.read()}))')
  awslocal sqs set-queue-attributes --queue-url "$QUEUE_URL" --attributes "$QUEUE_ATTRIBUTES"
  awslocal sns subscribe --topic-arn "$TOPIC_ARN" --protocol sqs \
    --notification-endpoint "$QUEUE_ARN" --attributes RawMessageDelivery=true
done
