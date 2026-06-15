package com.miscobros.blockchain.application;

import java.util.Optional;

public interface DebtRegistryBlockchainClient {
    Optional<String> createDebt(String onchainDebtId, String commitment);
}

