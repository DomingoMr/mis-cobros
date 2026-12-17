package com.miscobros.security.config;

import com.miscobros.blockchain.config.BlockchainProperties;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Prevents the shipped public development key and Hardhat profile from signing on external networks. */
@Component
public class DevelopmentBlockchainGuard {
    private static final String DEVELOPMENT_KEY_FINGERPRINT = "60a09e4357868c1e9b801052726d061c370429f723db84523ed58ac354f6eb8a";

    public DevelopmentBlockchainGuard(BlockchainProperties blockchain, Environment environment) {
        if (!blockchain.enabled()) return;
        boolean hardhat = Arrays.asList(environment.getActiveProfiles()).contains("hardhat");
        String key = canonicalKey(blockchain.relayerPrivateKey());
        if (!(hardhat || DEVELOPMENT_KEY_FINGERPRINT.equals(fingerprint(key)))) return;
        URI rpc;
        try { rpc = URI.create(blockchain.rpcUrl()); }
        catch (RuntimeException error) { throw new IllegalStateException("Development blockchain configuration requires a loopback RPC"); }
        if (blockchain.chainId() != 31337 || !Set.of("localhost", "127.0.0.1", "::1", "[::1]").contains(rpc.getHost())
            || !("http".equals(rpc.getScheme()) || "https".equals(rpc.getScheme()))
            || rpc.getUserInfo() != null || rpc.getQuery() != null || rpc.getFragment() != null) {
            throw new IllegalStateException("The Hardhat profile and shipped development key are restricted to loopback chain 31337");
        }
    }

    private static String fingerprint(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) { throw new IllegalStateException("SHA-256 unavailable", error); }
    }

    private static String canonicalKey(String value) {
        if (value == null || value.isBlank()) return "";
        String hex = value.trim().toLowerCase(Locale.ROOT).replaceFirst("^0x", "");
        if (!hex.matches("[0-9a-f]+")) return value;
        hex = new java.math.BigInteger(hex, 16).toString(16);
        return hex.length() <= 64 ? "0x" + "0".repeat(64 - hex.length()) + hex : value;
    }
}
