package com.miscobros.casefile.application;

import com.miscobros.casefile.api.CreateCaseFileRequest;

final class CaseFileApplicationMapper {
    private CaseFileApplicationMapper() {
    }

    static CaseFilePayload toPayload(CreateCaseFileRequest request) {
        return new CaseFilePayload(
            request.caseFile().caseNumber(),
            request.caseFile().procedureType(),
            request.caseFile().documentCategory(),
            request.caseFile().subject(),
            request.caseFile().description(),
            request.caseFile().responsibleUnit(),
            request.caseFile().responsiblePerson(),
            request.recipient().name(),
            request.recipient().taxId(),
            request.recipient().postalAddress(),
            request.recipient().email(),
            request.recipient().phone(),
            request.sender().administrationName(),
            request.sender().unitName(),
            request.sender().email(),
            request.sender().phone(),
            request.communication().title(),
            request.communication().body(),
            request.communication().templateName(),
            request.communication().priority(),
            request.communication().responseDeadline(),
            request.evidenceNoticeAccepted());
    }
}
