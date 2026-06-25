package com.miscobros.blockchain.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.miscobros.blockchain.config.BlockchainProperties;
import org.junit.jupiter.api.Test;

class Web3jNotificationEvidenceBlockchainClientTests {
    @Test
    void disabledBlockchainReturnsEmptyWithoutSubmitting() {
        var client = new Web3jNotificationEvidenceBlockchainClient(new BlockchainProperties(
            false,
            31337,
            "",
            "",
            "",
            "",
            250000,
            ""));

        assertThat(client.createCaseFile(bytes32("01"), bytes32("02"))).isEmpty();
    }

    @Test
    void enabledBlockchainRequiresCompleteConfiguration() {
        var client = new Web3jNotificationEvidenceBlockchainClient(new BlockchainProperties(
            true,
            31337,
            "http://127.0.0.1:8545",
            "",
            "0xf39Fd6e51aad88F6F4ce6aB8827279cffFb92266",
            "0xac0974bec39a17e36ba4a6b4d238ff944bacb478cbed5efcae784d7bf4f2ff80",
            250000,
            ""));

        assertThatThrownBy(() -> client.createCaseFile(bytes32("01"), bytes32("02")))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("miscobros.blockchain.registry-address");
    }

    private static String bytes32(String lastByte) {
        return "0x" + "0".repeat(62) + lastByte;
    }
}
