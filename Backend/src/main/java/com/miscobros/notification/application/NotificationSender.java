package com.miscobros.notification.application;

public interface NotificationSender {
    NotificationSendResult send(NotificationMessage message);
}
