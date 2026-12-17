package com.miscobros.casefile.domain;

public enum BlockchainStatus {
    PENDING_ONCHAIN,
    PREPARED,
    SUBMITTED,
    CONFIRMED,
    FAILED_RETRYABLE,
    FAILED_FINAL
}

