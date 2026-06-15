package com.miscobros.debt.application;

import com.miscobros.debt.api.CreateDebtResponse;
import com.miscobros.debt.persistence.DebtClaimRecord;

final class DebtResponseMapper {
    private DebtResponseMapper() {
    }

    static CreateDebtResponse toResponse(DebtClaimRecord record) {
        return new CreateDebtResponse(
            record.id(),
            record.status(),
            record.blockchainStatus(),
            record.onchainDebtId(),
            record.commitment(),
            record.transactionHash(),
            record.amount(),
            record.originDate(),
            record.createdAt());
    }
}

