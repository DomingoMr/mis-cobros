package com.miscobros.blockchain.application;

public record BlockchainReceipt(Status status, Long blockNumber, String blockHash, String error) {
    public enum Status {
        PENDING,
        CONFIRMED,
        REVERTED
    }
}
