package com.miscobros.casefile.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record CaseFileDetailRecord(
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
    String recipientName,
    String recipientTaxId,
    String recipientPostalAddress,
    String recipientEmail,
    String recipientPhone,
    String issuingAdministration,
    String issuingUnit,
    String senderEmail,
    String senderPhone
) {
}
