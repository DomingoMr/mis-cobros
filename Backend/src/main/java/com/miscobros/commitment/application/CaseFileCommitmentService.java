package com.miscobros.commitment.application;

import com.miscobros.casefile.application.CaseFilePayload;
import java.util.UUID;

public interface CaseFileCommitmentService {
    CommitmentResult createCommitment(UUID caseFileId, CaseFilePayload payload);

    String requestHash(CaseFilePayload payload);
}
