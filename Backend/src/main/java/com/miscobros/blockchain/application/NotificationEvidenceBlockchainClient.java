package com.miscobros.blockchain.application;

import java.util.Optional;

public interface NotificationEvidenceBlockchainClient {
    Optional<String> createCaseFile(String onchainRecordId, String commitment);

    Optional<String> closeCaseFile(String onchainRecordId, String closingCommitment);

    Optional<String> cancelCaseFile(String onchainRecordId, String cancellationCommitment);

    Optional<String> registerNotification(String onchainRecordId);
}
