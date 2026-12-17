package com.miscobros.blockchain.application;

import java.math.BigInteger;

public interface NotificationEvidenceBlockchainClient {
    BigInteger pendingNonce();

    PreparedBlockchainTransaction prepare(String action, String onchainRecordId, String commitment, BigInteger nonce);

    void broadcast(String rawTransaction, String expectedHash);

    BlockchainReceipt receipt(String transactionHash);
}
