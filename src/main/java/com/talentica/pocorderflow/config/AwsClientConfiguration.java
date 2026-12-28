package com.talentica.pocorderflow.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.SnsClientBuilder;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;

import java.net.URI;

@Configuration
public class AwsClientConfiguration {

    private final String endpointUrl;
    private final String accessKeyId;
    private final String secretAccessKey;
    private final Region region;

    public AwsClientConfiguration(
            @Value("${aws.endpoint-url:}") String endpointUrl,
            @Value("${aws.access-key-id:test}") String accessKeyId,
            @Value("${aws.secret-access-key:test}") String secretAccessKey,
            @Value("${aws.region:us-east-1}") String region) {
        this.endpointUrl = endpointUrl;
        this.accessKeyId = accessKeyId;
        this.secretAccessKey = secretAccessKey;
        this.region = Region.of(region);
    }

    @Bean
    DynamoDbClient dynamoDbClient() {
        DynamoDbClientBuilder builder = DynamoDbClient.builder()
                .region(region)
                .credentialsProvider(credentialsProvider());
        configureEndpoint(builder::endpointOverride);
        return builder.build();
    }

    @Bean
    SnsClient snsClient() {
        SnsClientBuilder builder = SnsClient.builder()
                .region(region)
                .credentialsProvider(credentialsProvider());
        configureEndpoint(builder::endpointOverride);
        return builder.build();
    }

    @Bean
    SqsClient sqsClient() {
        SqsClientBuilder builder = SqsClient.builder()
                .region(region)
                .credentialsProvider(credentialsProvider());
        configureEndpoint(builder::endpointOverride);
        return builder.build();
    }

    private AwsCredentialsProvider credentialsProvider() {
        if (endpointUrl.isBlank()) {
            return DefaultCredentialsProvider.create();
        }
        return StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKeyId, secretAccessKey));
    }

    private void configureEndpoint(java.util.function.Consumer<URI> endpointConfigurer) {
        if (!endpointUrl.isBlank()) {
            endpointConfigurer.accept(URI.create(endpointUrl));
        }
    }
}
