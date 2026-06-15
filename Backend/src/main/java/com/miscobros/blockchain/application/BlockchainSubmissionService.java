package com.miscobros.blockchain.application;

import com.miscobros.blockchain.config.BlockchainProperties;
import com.miscobros.debt.persistence.DebtClaimRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class BlockchainSubmissionService {
    private final DebtClaimRepository repository;
    private final DebtRegistryBlockchainClient blockchainClient;
    private final BlockchainProperties properties;

    BlockchainSubmissionService(
        DebtClaimRepository repository,
        DebtRegistryBlockchainClient blockchainClient,
        BlockchainProperties properties
    ) {
        this.repository = repository;
        this.blockchainClient = blockchainClient;
        this.properties = properties;
    }

    public void submitCreateDebtIfConfigured(UUID debtId) {
        repository.findPendingBlockchainDebt(debtId).ifPresent(pendingDebt -> {
            try {
                blockchainClient.createDebt(pendingDebt.onchainDebtId(), pendingDebt.commitment())
                    .ifPresent(txHash -> repository.markBlockchainSent(
                        debtId,
                        properties.chainId(),
                        properties.debtRegistryAddress(),
                        properties.relayerFromAddress(),
                        txHash));
            } catch (RuntimeException exception) {
                repository.markBlockchainFailed(debtId, "Blockchain transaction failed");
            }
        });
    }
}

