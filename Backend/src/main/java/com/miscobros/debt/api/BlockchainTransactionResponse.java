package com.miscobros.debt.api;

import java.time.Instant;
import java.util.UUID;

public record BlockchainTransactionResponse(
    UUID id,
    String action,
    String status,
    Long chainId,
    String contractAddress,
    String fromAddress,
    String transactionHash,
    String errorMessage,
    int attempts,
    UUID notificationScheduleId,
    Integer notificationSequenceNumber,
    Instant createdAt,
    Instant updatedAt
) {
}
