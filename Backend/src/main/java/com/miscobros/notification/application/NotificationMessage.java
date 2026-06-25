package com.miscobros.notification.application;

import java.time.LocalDate;
import java.util.UUID;

public record NotificationMessage(
    UUID caseFileId,
    UUID scheduleId,
    int sequenceNumber,
    LocalDate scheduledDate,
    NotificationChannel channel,
    String recipientEmail,
    String recipientPhone,
    String caseNumber,
    String subject,
    String senderEmail,
    String senderPhone
) {
}
