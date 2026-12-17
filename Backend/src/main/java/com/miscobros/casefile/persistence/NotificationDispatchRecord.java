package com.miscobros.casefile.persistence;

import java.time.LocalDate;
import java.util.UUID;

public record NotificationDispatchRecord(
    UUID scheduleId,
    UUID caseFileId,
    int sequenceNumber,
    LocalDate scheduledDate,
    String channel,
    String recipientEmail,
    String recipientPhone,
    String caseNumber,
    String subject,
    String senderEmail,
    String senderPhone
) {
}
