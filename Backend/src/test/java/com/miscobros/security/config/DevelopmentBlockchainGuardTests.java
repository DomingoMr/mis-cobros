package com.miscobros.security.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.miscobros.blockchain.config.BlockchainProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class DevelopmentBlockchainGuardTests {
    @Test
    void hardhatProfileCannotTargetAnExternalChain() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("local", "hardhat");
        assertThatThrownBy(() -> new DevelopmentBlockchainGuard(properties(137, "https://rpc.example.invalid", ""), environment))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("loopback chain 31337");
    }

    @Test
    void shippedDevelopmentKeyCannotBeUsedWithAnExternalRpcEvenWithoutTheProfile() {
        String publicDevelopmentKey = "0xac0974bec39a17e36ba4a6b4d238ff944bacb478cbed5efcae784d7bf4f2ff80";
        for (String key : java.util.List.of(publicDevelopmentKey, publicDevelopmentKey.substring(2), "000" + publicDevelopmentKey.substring(2))) {
            assertThatThrownBy(() -> new DevelopmentBlockchainGuard(properties(31337, "https://rpc.example.invalid", key), new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void localHardhatConfigurationRemainsUsable() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("local", "hardhat");
        assertThatCode(() -> new DevelopmentBlockchainGuard(properties(31337, "http://127.0.0.1:8545", ""), environment))
            .doesNotThrowAnyException();
    }

    private BlockchainProperties properties(long chain, String rpc, String key) {
        return new BlockchainProperties(true, chain, rpc, "", "", key, 250000, "");
    }
}
