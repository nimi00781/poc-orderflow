package com.talentica.pocorderflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.CreateTopicResponse;
import software.amazon.awssdk.services.sns.model.SubscribeRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueResponse;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.SetQueueAttributesRequest;

import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.is;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
class OrderFlowIntegrationTests {

    @Container
    private static final LocalStackContainer LOCALSTACK = new LocalStackContainer(
            DockerImageName.parse("localstack/localstack:3.8.1"))
            .withServices(LocalStackContainer.Service.DYNAMODB,
                    LocalStackContainer.Service.SNS,
                    LocalStackContainer.Service.SQS)
            .withEnv("SQS_ENDPOINT_STRATEGY", "path");

    private static final MockWebServer PAYMENT_SERVER = new MockWebServer();
    private static String inventoryQueueUrl;
    private static String notificationQueueUrl;
    private static String orderTopicArn;
    private static SqsClient testSqsClient;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) throws IOException {
        LOCALSTACK.start();
        PAYMENT_SERVER.start();
        provisionAwsResources();
        registry.add("aws.endpoint-url", () ->
                LOCALSTACK.getEndpointOverride(LocalStackContainer.Service.SQS).toString());
        registry.add("aws.region", () -> "us-east-1");
        registry.add("aws.access-key-id", () -> "test");
        registry.add("aws.secret-access-key", () -> "test");
        registry.add("orderflow.dynamodb.table-name", () -> "orders");
        registry.add("orderflow.sns.order-topic-arn", OrderFlowIntegrationTests::topicArn);
        registry.add("orderflow.queues.inventory-url", () -> inventoryQueueUrl);
        registry.add("orderflow.queues.notification-url", () -> notificationQueueUrl);
        registry.add("orderflow.poll-initial-delay-ms", () -> "60000");
        registry.add("orderflow.poll-delay-ms", () -> "60000");
        registry.add("payment.base-url", () -> PAYMENT_SERVER.url("/").toString());
    }

    @BeforeAll
    static void enqueuePaymentResponse() {
        PAYMENT_SERVER.enqueue(new MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("{\"status\":\"AUTHORIZED\"}"));
    }

    @AfterAll
    static void stopPaymentServer() throws IOException {
        PAYMENT_SERVER.shutdown();
        if (testSqsClient != null) {
            testSqsClient.close();
        }
    }

    @Test
    void securedCreateIsIdempotentAndFansOutToBothQueues() throws Exception {
        String request = """
                {
                  "customerId": "customer-7",
                  "items": [{"sku": "SKU-1", "quantity": 2, "unitPrice": 12.50}]
                }
                """;
        String firstResponse = mockMvc.perform(post("/api/orders")
                        .with(jwt())
                        .header("Idempotency-Key", "integration-key-1")
                        .contentType(APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is("PAYMENT_AUTHORIZED")))
                .andReturn().getResponse().getContentAsString();
        JsonNode firstOrder = objectMapper.readTree(firstResponse);
        String orderId = firstOrder.get("orderId").asText();

        mockMvc.perform(post("/api/orders")
                        .with(jwt())
                        .header("Idempotency-Key", "integration-key-1")
                        .contentType(APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderId", is(orderId)));
        mockMvc.perform(get("/api/orders/" + orderId).with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId", is(orderId)));

        assertEquals(1, PAYMENT_SERVER.getRequestCount());
        assertFalse(testSqsClient.receiveMessage(ReceiveMessageRequest.builder()
                .queueUrl(inventoryQueueUrl)
                .maxNumberOfMessages(10)
                .waitTimeSeconds(1)
                .build()).messages().isEmpty());
        assertFalse(testSqsClient.receiveMessage(ReceiveMessageRequest.builder()
                .queueUrl(notificationQueueUrl)
                .maxNumberOfMessages(10)
                .waitTimeSeconds(1)
                .build()).messages().isEmpty());
    }

    private static String topicArn() {
        return orderTopicArn;
    }

    private static void provisionAwsResources() {
        var credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test"));
        var region = Region.US_EAST_1;
        var endpoint = LOCALSTACK.getEndpointOverride(LocalStackContainer.Service.SQS);

        try (DynamoDbClient dynamo = DynamoDbClient.builder()
                .endpointOverride(endpoint).region(region).credentialsProvider(credentials).build();
             SnsClient sns = SnsClient.builder()
                     .endpointOverride(endpoint).region(region).credentialsProvider(credentials).build();
             SqsClient sqs = SqsClient.builder()
                     .endpointOverride(endpoint).region(region).credentialsProvider(credentials).build()) {
            dynamo.createTable(CreateTableRequest.builder()
                    .tableName("orders")
                    .attributeDefinitions(AttributeDefinition.builder()
                            .attributeName("orderId").attributeType(ScalarAttributeType.S).build())
                    .keySchema(KeySchemaElement.builder()
                            .attributeName("orderId").keyType(KeyType.HASH).build())
                    .billingMode(BillingMode.PAY_PER_REQUEST)
                    .build());
            CreateTopicResponse topic = sns.createTopic(builder -> builder.name("order-events"));
            orderTopicArn = topic.topicArn();
            inventoryQueueUrl = createQueueAndSubscribe(sqs, sns, topic.topicArn(), "order-inventory");
            notificationQueueUrl = createQueueAndSubscribe(sqs, sns, topic.topicArn(), "order-notifications");
        }
        testSqsClient = SqsClient.builder()
                .endpointOverride(endpoint)
                .region(region)
                .credentialsProvider(credentials)
                .build();
    }

    private static String createQueueAndSubscribe(
            SqsClient sqs, SnsClient sns, String topicArn, String queueName) {
        CreateQueueResponse queue = sqs.createQueue(builder -> builder.queueName(queueName));
        String queueUrl = queue.queueUrl();
        String queueArn = sqs.getQueueAttributes(GetQueueAttributesRequest.builder()
                .queueUrl(queueUrl)
                .attributeNames(QueueAttributeName.QUEUE_ARN)
                .build()).attributes().get(QueueAttributeName.QUEUE_ARN);
        String policy = String.format(
                "{\"Version\":\"2012-10-17\",\"Statement\":[{\"Effect\":\"Allow\","
                        + "\"Principal\":{\"Service\":\"sns.amazonaws.com\"},"
                        + "\"Action\":\"sqs:SendMessage\",\"Resource\":\"%s\","
                        + "\"Condition\":{\"ArnEquals\":{\"aws:SourceArn\":\"%s\"}}}]}",
                queueArn, topicArn);
        sqs.setQueueAttributes(SetQueueAttributesRequest.builder()
                .queueUrl(queueUrl)
                .attributes(Map.of(QueueAttributeName.POLICY, policy))
                .build());
        sns.subscribe(SubscribeRequest.builder()
                .topicArn(topicArn)
                .protocol("sqs")
                .endpoint(queueArn)
                .attributes(Map.of("RawMessageDelivery", "true"))
                .build());
        return queueUrl;
    }
}
