package com.miscobros.blockchain.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "miscobros.blockchain")
public record BlockchainProperties(
    boolean enabled,
    long chainId,
    String rpcUrl,
    String debtRegistryAddress,
    String relayerFromAddress,
    String relayerPrivateKey,
    long gasLimit
) {
}

