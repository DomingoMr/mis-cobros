package com.miscobros.casefile.api;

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
