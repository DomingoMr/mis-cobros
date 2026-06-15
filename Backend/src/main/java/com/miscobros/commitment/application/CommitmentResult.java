package com.miscobros.commitment.application;

public record CommitmentResult(
    String onchainDebtId,
    String commitment,
    String payloadDigest,
    byte[] salt,
    String algorithm,
    String keyId,
    int schemaVersion
) {
}

