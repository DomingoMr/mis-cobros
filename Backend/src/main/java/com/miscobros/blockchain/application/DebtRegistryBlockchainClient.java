package com.miscobros.blockchain.application;

import java.util.Optional;

public interface DebtRegistryBlockchainClient {
    Optional<String> createDebt(String onchainDebtId, String commitment);

    Optional<String> closeDebt(String onchainDebtId, String closingCommitment);

    Optional<String> cancelDebt(String onchainDebtId, String cancellationCommitment);

    Optional<String> registerNotification(String onchainDebtId);
}
