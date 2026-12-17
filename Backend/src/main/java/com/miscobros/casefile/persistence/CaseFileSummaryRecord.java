package com.miscobros.casefile.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record CaseFileSummaryRecord(
    UUID id,
    String caseNumber,
    String subject,
    String procedureType,
    String recipientName,
    LocalDate responseDeadline,
    String status,
    String blockchainStatus,
    Instant createdAt
) {
}
