package com.miscobros.notification.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.core.retry.RetryPolicy;
import software.amazon.awssdk.services.sesv2.SesV2Client;

@Configuration
@ConditionalOnProperty(name = "miscobros.notifications.delivery.provider", havingValue = "aws")
class AwsNotificationClientConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger(AwsNotificationClientConfig.class);

    private final NotificationDeliveryProperties properties;

    AwsNotificationClientConfig(NotificationDeliveryProperties properties) {
        this.properties = properties;
    }

    @Bean
    SesV2Client sesV2Client() {
        LOGGER.info(
            "Configuring Amazon SES client region={} fromEmail={} credentialsSource={}",
            properties.aws().region(),
            properties.aws().ses().fromEmail(),
            credentialsSource());
        return SesV2Client.builder()
            .region(Region.of(properties.aws().region()))
            .credentialsProvider(credentialsProvider())
            // A timed-out POST may already have been accepted. The durable dispatcher,
            // rather than the SDK, decides whether another attempt is safe.
            .overrideConfiguration(configuration -> configuration.retryPolicy(RetryPolicy.none()))
            .build();
    }

    private AwsCredentialsProvider credentialsProvider() {
        String accessKeyId = properties.aws().accessKeyId();
        String secretAccessKey = properties.aws().secretAccessKey();
        if (hasText(accessKeyId) && hasText(secretAccessKey)) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKeyId, secretAccessKey));
        }
        return DefaultCredentialsProvider.create();
    }

    private String credentialsSource() {
        if (hasText(properties.aws().accessKeyId()) && hasText(properties.aws().secretAccessKey())) {
            return "static-properties";
        }
        return "default-provider-chain";
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
