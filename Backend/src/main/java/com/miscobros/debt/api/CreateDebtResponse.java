package com.miscobros.debt.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CreateDebtResponse(
    UUID id,
    String status,
    String blockchainStatus,
    String onchainDebtId,
    String commitment,
    String transactionHash,
    BigDecimal amount,
    LocalDate originDate,
    Instant createdAt,
    List<NotificationScheduleItemResponse> notificationSchedule
) {
}
