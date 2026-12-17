package com.miscobros.notification.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AwsNotificationClientConfigTests {
    @Test
    void sesDoesNotRetryAnAmbiguouslyAcceptedPostInsideTheSdk() {
        var properties = new NotificationDeliveryProperties();
        properties.aws().setRegion("eu-north-1");
        properties.aws().setAccessKeyId("synthetic-access-key");
        properties.aws().setSecretAccessKey("synthetic-secret-key");
        properties.aws().ses().setFromEmail("sender@example.invalid");

        try (var client = new AwsNotificationClientConfig(properties).sesV2Client()) {
            var policy = client.serviceClientConfiguration().overrideConfiguration().retryPolicy().orElseThrow();
            assertThat(policy.numRetries()).isZero();
        }
    }
}
