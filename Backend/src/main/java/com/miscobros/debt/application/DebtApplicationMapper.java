package com.miscobros.debt.application;

import com.miscobros.debt.api.CreateDebtRequest;

final class DebtApplicationMapper {
    private DebtApplicationMapper() {
    }

    static DebtPayload toPayload(CreateDebtRequest request) {
        return new DebtPayload(
            request.debtor().name(),
            request.debtor().taxId(),
            request.debtor().postalAddress(),
            request.debtor().email(),
            request.debtor().phone(),
            request.creditor().email(),
            request.creditor().phone(),
            request.creditor().iban(),
            request.debt().amount(),
            request.debt().originDate(),
            request.debt().reason(),
            request.disclaimerAccepted());
    }
}

