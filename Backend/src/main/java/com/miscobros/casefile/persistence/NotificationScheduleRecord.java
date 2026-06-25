package com.miscobros.casefile.persistence;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public record NotificationScheduleRecord(
    int sequenceNumber,
    LocalDate scheduledDate,
    String channel,
    String status,
    String provider,
    String providerMessageId,
    OffsetDateTime sentAt,
    String lastErrorMessage
) {
}
