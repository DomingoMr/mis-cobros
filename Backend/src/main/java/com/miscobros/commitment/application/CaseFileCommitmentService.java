package com.miscobros.commitment.application;

import com.miscobros.casefile.application.CaseFilePayload;
import java.util.UUID;

public interface CaseFileCommitmentService {
    int CURRENT_REQUEST_HASH_VERSION = 2;

    CommitmentResult createCommitment(UUID caseFileId, CaseFilePayload payload);

    default String requestHash(CaseFilePayload payload) {
        return requestHash(payload, CURRENT_REQUEST_HASH_VERSION);
    }

    String requestHash(CaseFilePayload payload, int version);
}
