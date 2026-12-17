package com.miscobros.blockchain.persistence;

import java.util.UUID;

public record BlockchainWorkItem(
    UUID id, UUID caseFileId, String action, Integer sequenceNumber, String status,
    String recordId, String commitment, String rawTransaction, String transactionHash,
    Long nonce, Long chainId, String contractAddress, String fromAddress, int attempts,
    String operationKey
) {
    @Override
    public String toString() {
        return "BlockchainWorkItem[id=" + id + ", caseFileId=" + caseFileId + ", action=" + action
            + ", sequenceNumber=" + sequenceNumber + ", status=" + status
            + ", rawTransaction=<redacted>, transactionHash=" + transactionHash + ", nonce=" + nonce + "]";
    }
}
