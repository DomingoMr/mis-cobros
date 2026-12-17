package com.miscobros.casefile.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record CaseFileSummaryResponse(
    UUID id,
    String caseNumber,
    String subject,
    String procedureType,
    String recipientName,
    LocalDate responseDeadline,
    String status,
    String blockchainStatus,
    Instant createdAt,
    int completedNotifications,
    int pendingNotifications
) {
}
