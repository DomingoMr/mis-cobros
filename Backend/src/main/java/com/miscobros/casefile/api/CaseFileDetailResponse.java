package com.miscobros.casefile.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CaseFileDetailResponse(
    UUID id,
    String status,
    String blockchainStatus,
    String onchainRecordId,
    String commitment,
    String transactionHash,
    String caseNumber,
    String procedureType,
    String documentCategory,
    String subject,
    String description,
    String responsibleUnit,
    String responsiblePerson,
    LocalDate responseDeadline,
    String templateName,
    String priority,
    String communicationTitle,
    String communicationBody,
    Instant createdAt,
    RecipientResponse recipient,
    SenderResponse sender,
    int completedNotifications,
    int pendingNotifications,
    List<BlockchainTransactionResponse> blockchainTransactions,
    List<NotificationScheduleItemResponse> notificationSchedule
) {
    public record RecipientResponse(
        String name,
        String taxId,
        String postalAddress,
        String email,
        String phone
    ) {
    }

    public record SenderResponse(
        String administrationName,
        String unitName,
        String email,
        String phone
    ) {
    }
}
