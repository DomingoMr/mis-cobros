package com.miscobros.debt.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record DebtClaimDetailRecord(
    UUID id,
    String status,
    String blockchainStatus,
    String onchainDebtId,
    String commitment,
    String transactionHash,
    BigDecimal amount,
    LocalDate originDate,
    String reason,
    Instant createdAt,
    String debtorName,
    String debtorTaxId,
    String debtorPostalAddress,
    String debtorEmail,
    String debtorPhone,
    String creditorEmail,
    String creditorPhone,
    String creditorIban
) {
}
