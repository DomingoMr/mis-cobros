package com.miscobros.debt.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record DebtDetailResponse(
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
    DebtorResponse debtor,
    CreditorResponse creditor,
    int completedNotifications,
    int pendingNotifications,
    List<BlockchainTransactionResponse> blockchainTransactions,
    List<NotificationScheduleItemResponse> notificationSchedule
) {
    public record DebtorResponse(
        String name,
        String taxId,
        String postalAddress,
        String email,
        String phone
    ) {
    }

    public record CreditorResponse(
        String email,
        String phone,
        String iban
    ) {
    }
}
