package com.miscobros.notification.application;

import java.util.Locale;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
    name = "miscobros.notifications.delivery.provider",
    havingValue = "mock"
)
class MockNotificationSender implements NotificationSender {
    @Override
    public NotificationSendResult send(NotificationMessage message) {
        String messageId = "mock-%s-%s-%d".formatted(
            message.channel().name().toLowerCase(Locale.ROOT),
            message.caseFileId(),
            message.sequenceNumber());
        return new NotificationSendResult("MOCK", messageId);
    }
}
