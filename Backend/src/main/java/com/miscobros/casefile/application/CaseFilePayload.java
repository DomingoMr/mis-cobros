package com.miscobros.casefile.application;

import java.time.LocalDate;

public record CaseFilePayload(
    String caseNumber,
    String procedureType,
    String documentCategory,
    String subject,
    String description,
    String responsibleUnit,
    String responsiblePerson,
    String recipientName,
    String recipientTaxId,
    String recipientPostalAddress,
    String recipientEmail,
    String recipientPhone,
    String issuingAdministration,
    String issuingUnit,
    String senderEmail,
    String senderPhone,
    String communicationTitle,
    String communicationBody,
    String templateName,
    String priority,
    LocalDate responseDeadline,
    boolean evidenceNoticeAccepted
) {
}
