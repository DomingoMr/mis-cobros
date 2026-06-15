package com.miscobros.debt.application;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DebtPayload(
    String debtorName,
    String debtorTaxId,
    String debtorPostalAddress,
    String debtorEmail,
    String debtorPhone,
    String creditorEmail,
    String creditorPhone,
    String creditorIban,
    BigDecimal amount,
    LocalDate originDate,
    String reason,
    boolean disclaimerAccepted
) {
}

