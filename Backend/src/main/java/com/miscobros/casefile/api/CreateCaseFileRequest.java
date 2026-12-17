package com.miscobros.casefile.api;

import com.miscobros.casefile.application.SchedulePolicy;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public record CreateCaseFileRequest(
    @Valid @NotNull CaseFileData caseFile,
    @Valid @NotNull RecipientData recipient,
    @Valid @NotNull SenderData sender,
    @Valid @NotNull CommunicationData communication,
    @AssertTrue boolean evidenceNoticeAccepted
) {
    public record CaseFileData(
        @NotBlank @Size(max = 80) String caseNumber,
        @NotBlank @Size(max = 120) String procedureType,
        @NotBlank @Size(max = 120) String documentCategory,
        @NotBlank @Size(max = 220) String subject,
        @NotBlank @Size(max = 5000) String description,
        @NotBlank @Size(max = 160) String responsibleUnit,
        @NotBlank @Size(max = 160) String responsiblePerson
    ) {
    }

    public record RecipientData(
        @NotBlank @Size(max = 180) String name,
        @NotBlank @Size(max = 32) String taxId,
        @NotBlank @Size(max = 300) String postalAddress,
        @NotBlank @Email @Size(max = 180) String email,
        @NotBlank @Size(max = 40) String phone
    ) {
    }

    public record SenderData(
        @NotBlank @Size(max = 180) String administrationName,
        @NotBlank @Size(max = 160) String unitName,
        @NotBlank @Email @Size(max = 180) String email,
        @NotBlank @Size(max = 40) String phone
    ) {
    }

    public record CommunicationData(
        @NotBlank @Size(max = 220) String title,
        @NotBlank @Size(max = 5000) String body,
        @NotBlank @Size(max = 120) String templateName,
        @NotBlank @Size(max = 30) String priority,
        @NotNull LocalDate responseDeadline
    ) {
        @AssertTrue(message = "responseDeadline must be within the next 366 days")
        @JsonIgnore
        public boolean isResponseDeadlineWithinAllowedHorizon() {
            return responseDeadline == null || SchedulePolicy.withinAllowedHorizon(responseDeadline);
        }
    }
}
