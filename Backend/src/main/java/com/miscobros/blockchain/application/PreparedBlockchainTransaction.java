package com.miscobros.blockchain.application;

import java.math.BigInteger;

/** Signed transaction that must be durably stored before its first broadcast. */
public record PreparedBlockchainTransaction(String transactionHash, String rawTransaction, BigInteger nonce) {
    @Override
    public String toString() {
        return "PreparedBlockchainTransaction[transactionHash=" + transactionHash + ", nonce=" + nonce + "]";
    }
}
