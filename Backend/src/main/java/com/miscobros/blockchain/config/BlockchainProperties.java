package com.miscobros.blockchain.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "miscobros.blockchain")
public record BlockchainProperties(
    boolean enabled,
    long chainId,
    String rpcUrl,
    String registryAddress,
    String relayerFromAddress,
    String relayerPrivateKey,
    long gasLimit,
    String explorerUrl
) {
    public String transactionExplorerUrl(String txHash) {
        if (txHash == null || txHash.isBlank() || explorerUrl == null || explorerUrl.isBlank()) {
            return null;
        }
        return explorerUrl.stripTrailing().replaceAll("/$", "") + "/tx/" + txHash;
    }
}
