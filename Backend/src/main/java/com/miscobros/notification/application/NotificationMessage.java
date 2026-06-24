package com.miscobros.notification.application;

import java.time.LocalDate;
import java.util.UUID;

public record NotificationMessage(
    UUID debtId,
    UUID scheduleId,
    int sequenceNumber,
    LocalDate scheduledDate,
    NotificationChannel channel,
    String debtorEmail,
    String debtorPhone
) {
}
