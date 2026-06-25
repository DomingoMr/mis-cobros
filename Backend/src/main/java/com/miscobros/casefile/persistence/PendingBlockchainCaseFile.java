package com.miscobros.casefile.persistence;

import java.util.UUID;

public record PendingBlockchainCaseFile(
    UUID id,
    String onchainRecordId,
    String commitment
) {
}
