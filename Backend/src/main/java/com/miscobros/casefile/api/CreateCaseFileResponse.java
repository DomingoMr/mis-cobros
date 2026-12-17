package com.miscobros.casefile.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CreateCaseFileResponse(
    UUID id,
    String status,
    String blockchainStatus,
    String onchainRecordId,
    String commitment,
    String transactionHash,
    String transactionExplorerUrl,
    String caseNumber,
    String subject,
    String procedureType,
    String recipientName,
    LocalDate responseDeadline,
    Instant createdAt,
    List<NotificationScheduleItemResponse> notificationSchedule
) {
}
