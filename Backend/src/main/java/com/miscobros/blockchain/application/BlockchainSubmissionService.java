package com.miscobros.blockchain.application;

import com.miscobros.blockchain.config.BlockchainProperties;
import com.miscobros.casefile.application.CaseFileQueryService;
import com.miscobros.casefile.persistence.CaseFileRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class BlockchainSubmissionService {
    private final CaseFileRepository repository;
    private final NotificationEvidenceBlockchainClient blockchainClient;
    private final BlockchainProperties properties;

    BlockchainSubmissionService(
        CaseFileRepository repository,
        NotificationEvidenceBlockchainClient blockchainClient,
        BlockchainProperties properties
    ) {
        this.repository = repository;
        this.blockchainClient = blockchainClient;
        this.properties = properties;
    }

    public void submitCreateCaseFileIfConfigured(UUID caseFileId) {
        repository.findPendingBlockchainCaseFile(caseFileId).ifPresent(pendingCaseFile -> {
            try {
                blockchainClient.createCaseFile(pendingCaseFile.onchainRecordId(), pendingCaseFile.commitment())
                    .ifPresent(txHash -> repository.markBlockchainSent(
                        caseFileId,
                        properties.chainId(),
                        properties.registryAddress(),
                        properties.relayerFromAddress(),
                        txHash));
            } catch (RuntimeException exception) {
                repository.markBlockchainFailed(caseFileId, "Blockchain transaction failed");
            }
        });
    }

    public Optional<String> submitCloseCaseFileIfConfigured(UUID caseFileId) {
        return submitLifecycleCaseFileIfConfigured(caseFileId, "CLOSE_CASE_FILE", blockchainClient::closeCaseFile);
    }

    public Optional<String> submitCancelCaseFileIfConfigured(UUID caseFileId) {
        return submitLifecycleCaseFileIfConfigured(caseFileId, "CANCEL_CASE_FILE", blockchainClient::cancelCaseFile);
    }

    public Optional<String> submitNotificationIfConfigured(
        UUID caseFileId,
        UUID notificationScheduleId,
        int notificationSequenceNumber
    ) {
        if (!properties.enabled()) {
            return Optional.empty();
        }

        var blockchainCaseFile = repository.findBlockchainCaseFileById(caseFileId)
            .orElseThrow(CaseFileQueryService.CaseFileNotFoundException::new);
        UUID transactionId = UUID.randomUUID();
        repository.insertBlockchainTransaction(
            transactionId,
            caseFileId,
            "REGISTER_NOTIFICATION",
            notificationScheduleId,
            notificationSequenceNumber);

        try {
            Optional<String> transactionHash = blockchainClient.registerNotification(blockchainCaseFile.onchainRecordId());
            transactionHash.ifPresent(txHash -> repository.markBlockchainTransactionSent(
                transactionId,
                properties.chainId(),
                properties.registryAddress(),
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

    private Optional<String> submitLifecycleCaseFileIfConfigured(
        UUID caseFileId,
        String action,
        NotificationEvidenceRegistryLifecycleOperation operation
    ) {
        if (!properties.enabled()) {
            return Optional.empty();
        }

        var blockchainCaseFile = repository.findBlockchainCaseFileById(caseFileId)
            .orElseThrow(CaseFileQueryService.CaseFileNotFoundException::new);
        UUID transactionId = UUID.randomUUID();
        repository.insertBlockchainTransaction(transactionId, caseFileId, action);

        try {
            Optional<String> transactionHash = operation.submit(
                blockchainCaseFile.onchainRecordId(),
                blockchainCaseFile.commitment());
            transactionHash.ifPresent(txHash -> repository.markBlockchainTransactionSent(
                transactionId,
                properties.chainId(),
                properties.registryAddress(),
                properties.relayerFromAddress(),
                txHash));
            return transactionHash;
        } catch (RuntimeException exception) {
            repository.markBlockchainTransactionFailed(transactionId, "Blockchain transaction failed");
            throw new BlockchainSubmissionException("Could not submit " + action + " transaction", exception);
        }
    }

    @FunctionalInterface
    private interface NotificationEvidenceRegistryLifecycleOperation {
        Optional<String> submit(String onchainRecordId, String commitment);
    }

    public static class BlockchainSubmissionException extends RuntimeException {
        BlockchainSubmissionException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
