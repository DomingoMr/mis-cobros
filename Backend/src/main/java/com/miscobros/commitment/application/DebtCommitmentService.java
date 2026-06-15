package com.miscobros.commitment.application;

import com.miscobros.debt.application.DebtPayload;
import java.util.UUID;

public interface DebtCommitmentService {
    CommitmentResult createCommitment(UUID debtId, DebtPayload payload);

    String requestHash(DebtPayload payload);
}

