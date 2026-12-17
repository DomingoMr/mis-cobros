package com.miscobros.blockchain.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.miscobros.blockchain.config.BlockchainProperties;
import com.miscobros.blockchain.persistence.BlockchainWorkItem;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SensitiveValueRedactionTests {
    @Test
    void blockchainConfigurationDoesNotExposePrivateKeyOrCredentialBearingUrls() {
        var properties = new BlockchainProperties(true, 31337,
            "https://rpc.example.invalid/test-api-credential", "0xregistry", "0xsender",
            "synthetic-private-value", 250000, "https://explorer.example.invalid/?key=synthetic-key");

        assertThat(properties.toString()).contains("chainId=31337", "<redacted>")
            .doesNotContain("synthetic-private-value", "test-api-credential", "synthetic-key");
    }

    @Test
    void blockchainWorkDoesNotExposeTheSignedPayload() {
        UUID id = UUID.randomUUID();
        var item = new BlockchainWorkItem(id, UUID.randomUUID(), "CREATE_CASE_FILE", null, "PREPARED",
            "record", "commitment", "synthetic-signed-payload", "0xtest-hash", 1L, 31337L,
            "0xregistry", "0xsender", 1, "CREATE:test");

        assertThat(item.toString()).contains(id.toString(), "CREATE_CASE_FILE", "0xtest-hash", "<redacted>")
            .doesNotContain("synthetic-signed-payload");
    }
}
