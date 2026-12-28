package com.talentica.pocorderflow;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "orderflow.poll-initial-delay-ms=3600000",
        "orderflow.poll-delay-ms=3600000"
})
@AutoConfigureMockMvc
class SecurityContextTests {

    @MockitoBean
    private DynamoDbClient dynamoDbClient;

    @MockitoBean
    private SnsClient snsClient;

    @MockitoBean
    private SqsClient sqsClient;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void orderEndpointsRejectRequestsWithoutBearerJwt() throws Exception {
        mockMvc.perform(get("/api/orders/order-1"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/orders"))
                .andExpect(status().isUnauthorized());
    }
}
