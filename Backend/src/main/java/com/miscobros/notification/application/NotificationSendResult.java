package com.miscobros.notification.application;

public record NotificationSendResult(
    String provider,
    String messageId
) {
}
