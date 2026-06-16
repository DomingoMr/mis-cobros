package com.miscobros.blockchain.application;

import com.miscobros.blockchain.config.BlockchainProperties;
import com.miscobros.debt.application.DebtQueryService;
import com.miscobros.debt.persistence.DebtClaimRepository;
import java.util.Optional;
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

    public Optional<String> submitCloseDebtIfConfigured(UUID debtId) {
        return submitLifecycleDebtIfConfigured(debtId, "CLOSE_DEBT", blockchainClient::closeDebt);
    }

    public Optional<String> submitCancelDebtIfConfigured(UUID debtId) {
        return submitLifecycleDebtIfConfigured(debtId, "CANCEL_DEBT", blockchainClient::cancelDebt);
    }

    public Optional<String> submitNotificationIfConfigured(
        UUID debtId,
        UUID notificationScheduleId,
        int notificationSequenceNumber
    ) {
        if (!properties.enabled()) {
            return Optional.empty();
        }

        var blockchainDebt = repository.findBlockchainDebtById(debtId)
            .orElseThrow(DebtQueryService.DebtNotFoundException::new);
        UUID transactionId = UUID.randomUUID();
        repository.insertBlockchainTransaction(
            transactionId,
            debtId,
            "REGISTER_NOTIFICATION",
            notificationScheduleId,
            notificationSequenceNumber);

        try {
            Optional<String> transactionHash = blockchainClient.registerNotification(blockchainDebt.onchainDebtId());
            transactionHash.ifPresent(txHash -> repository.markBlockchainTransactionSent(
                transactionId,
                properties.chainId(),
                properties.debtRegistryAddress(),
                properties.relayerFromAddress(),
                txHash));
            return transactionHash;
        } catch (RuntimeException exception) {
            repository.markBlockchainTransactionFailed(transactionId, "Blockchain transaction failed");
            throw new BlockchainSubmissionException(
                "Could not submit REGISTER_NOTIFICATION transaction",
                exception);
        }
    }

    private Optional<String> submitLifecycleDebtIfConfigured(
        UUID debtId,
        String action,
        DebtRegistryLifecycleOperation operation
    ) {
        if (!properties.enabled()) {
            return Optional.empty();
        }

        var blockchainDebt = repository.findBlockchainDebtById(debtId)
            .orElseThrow(DebtQueryService.DebtNotFoundException::new);
        UUID transactionId = UUID.randomUUID();
        repository.insertBlockchainTransaction(transactionId, debtId, action);

        try {
            Optional<String> transactionHash = operation.submit(
                blockchainDebt.onchainDebtId(),
                blockchainDebt.commitment());
            transactionHash.ifPresent(txHash -> repository.markBlockchainTransactionSent(
                transactionId,
                properties.chainId(),
                properties.debtRegistryAddress(),
                properties.relayerFromAddress(),
                txHash));
            return transactionHash;
        } catch (RuntimeException exception) {
            repository.markBlockchainTransactionFailed(transactionId, "Blockchain transaction failed");
            throw new BlockchainSubmissionException("Could not submit " + action + " transaction", exception);
        }
    }

    @FunctionalInterface
    private interface DebtRegistryLifecycleOperation {
        Optional<String> submit(String onchainDebtId, String commitment);
    }

    public static class BlockchainSubmissionException extends RuntimeException {
        BlockchainSubmissionException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
