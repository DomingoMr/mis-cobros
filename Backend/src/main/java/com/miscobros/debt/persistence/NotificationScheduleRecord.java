package com.miscobros.debt.persistence;

import java.time.LocalDate;

public record NotificationScheduleRecord(
    int sequenceNumber,
    LocalDate scheduledDate,
    String channel,
    String status
) {
}
