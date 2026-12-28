package com.talentica.pocorderflow.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

import java.util.function.Consumer;

@Component
public class SqsQueuePoller {

    private static final Logger logger = LoggerFactory.getLogger(SqsQueuePoller.class);
    private final SqsClient sqsClient;

    public SqsQueuePoller(SqsClient sqsClient) {
        this.sqsClient = sqsClient;
    }

    public void poll(String queueUrl, Consumer<String> messageHandler) {
        try {
            var response = sqsClient.receiveMessage(ReceiveMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .maxNumberOfMessages(10)
                    .waitTimeSeconds(2)
                    .build());
            for (Message message : response.messages()) {
                try {
                    messageHandler.accept(message.body());
                    sqsClient.deleteMessage(DeleteMessageRequest.builder()
                            .queueUrl(queueUrl)
                            .receiptHandle(message.receiptHandle())
                            .build());
                } catch (RuntimeException exception) {
                    logger.error("Could not process SQS message from {}", queueUrl, exception);
                }
            }
        } catch (SdkException exception) {
            logger.error("Could not poll SQS queue {}", queueUrl, exception);
        }
    }
}
