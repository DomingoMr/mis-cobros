package com.miscobros.debt.api;

import java.time.LocalDate;
import java.util.List;

public record NotificationScheduleItemResponse(
    int sequenceNumber,
    LocalDate scheduledDate,
    List<String> channels,
    String status,
    String timelineStatus
) {
}
