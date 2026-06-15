package com.miscobros.debt.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record DebtClaimSummaryRecord(
    UUID id,
    String debtorName,
    BigDecimal amount,
    LocalDate originDate,
    String status,
    String blockchainStatus,
    Instant createdAt
) {
}
