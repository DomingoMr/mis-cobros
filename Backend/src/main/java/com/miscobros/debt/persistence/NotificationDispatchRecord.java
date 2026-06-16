package com.miscobros.debt.persistence;

import java.time.LocalDate;
import java.util.UUID;

public record NotificationDispatchRecord(
    UUID scheduleId,
    UUID debtId,
    int sequenceNumber,
    LocalDate scheduledDate,
    String channel,
    String debtorEmail,
    String debtorPhone
) {
}
