package com.miscobros.debt.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record DebtSummaryResponse(
    UUID id,
    String debtorName,
    BigDecimal amount,
    LocalDate originDate,
    String status,
    String blockchainStatus,
    Instant createdAt,
    int completedNotifications,
    int pendingNotifications
) {
}
