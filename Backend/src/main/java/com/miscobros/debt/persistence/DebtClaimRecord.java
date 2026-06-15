package com.miscobros.debt.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record DebtClaimRecord(
    UUID id,
    String status,
    String blockchainStatus,
    String onchainDebtId,
    String commitment,
    String transactionHash,
    BigDecimal amount,
    LocalDate originDate,
    Instant createdAt
) {
}

