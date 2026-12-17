package com.miscobros.casefile.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record CaseFileRecord(
    UUID id,
    String status,
    String blockchainStatus,
    String onchainRecordId,
    String commitment,
    String transactionHash,
    String caseNumber,
    String subject,
    String procedureType,
    String recipientName,
    LocalDate responseDeadline,
    Instant createdAt
) {
}
