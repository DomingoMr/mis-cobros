package com.miscobros.debt.persistence;

import java.util.UUID;

public record PendingBlockchainDebt(
    UUID id,
    String onchainDebtId,
    String commitment
) {
}

