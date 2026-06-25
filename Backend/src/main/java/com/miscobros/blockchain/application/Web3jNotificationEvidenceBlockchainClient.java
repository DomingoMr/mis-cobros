package com.miscobros.blockchain.application;

import com.miscobros.blockchain.config.BlockchainProperties;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.datatypes.Function;
import org.web3j.abi.datatypes.generated.Bytes32;
import org.web3j.crypto.Credentials;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.methods.response.EthSendTransaction;
import org.web3j.protocol.http.HttpService;
import org.web3j.tx.RawTransactionManager;

@Component
class Web3jNotificationEvidenceBlockchainClient implements NotificationEvidenceBlockchainClient {
    private static final Logger LOGGER = LoggerFactory.getLogger(Web3jNotificationEvidenceBlockchainClient.class);
    private final BlockchainProperties properties;

    Web3jNotificationEvidenceBlockchainClient(BlockchainProperties properties) {
        this.properties = properties;
    }

    @Override
    public Optional<String> createCaseFile(String onchainRecordId, String commitment) {
        return sendNotificationEvidenceRegistryTransaction("createCaseFile", onchainRecordId, commitment);
    }

    @Override
    public Optional<String> closeCaseFile(String onchainRecordId, String closingCommitment) {
        return sendNotificationEvidenceRegistryTransaction("closeCaseFile", onchainRecordId, closingCommitment);
    }

    @Override
    public Optional<String> cancelCaseFile(String onchainRecordId, String cancellationCommitment) {
        return sendNotificationEvidenceRegistryTransaction("cancelCaseFile", onchainRecordId, cancellationCommitment);
    }

    @Override
    public Optional<String> registerNotification(String onchainRecordId) {
        return sendNotificationEvidenceRegistryTransaction(
            "registerNotification",
            List.of(new Bytes32(hexToBytes(onchainRecordId))));
    }

    private Optional<String> sendNotificationEvidenceRegistryTransaction(String functionName, String onchainRecordId, String commitment) {
        return sendNotificationEvidenceRegistryTransaction(
            functionName,
            List.of(new Bytes32(hexToBytes(onchainRecordId)), new Bytes32(hexToBytes(commitment))));
    }

    private Optional<String> sendNotificationEvidenceRegistryTransaction(String functionName, List<org.web3j.abi.datatypes.Type> inputs) {
        if (!properties.enabled()) {
            return Optional.empty();
        }
        validateConfiguration();

        LOGGER.info("Submitting blockchain transaction: function={} rpcUrl={} chainId={} contract={} relayer={}",
            functionName, properties.rpcUrl(), properties.chainId(),
            properties.registryAddress(), properties.relayerFromAddress());

        Web3j web3j = Web3j.build(new HttpService(properties.rpcUrl()));
        try {
            Function function = new Function(
                functionName,
                inputs,
                List.of());
            String data = FunctionEncoder.encode(function);
            LOGGER.info("Encoded calldata: {}", data.substring(0, Math.min(data.length(), 20)));
            Credentials credentials = Credentials.create(properties.relayerPrivateKey());
            LOGGER.info("Signing with address: {}", credentials.getAddress());
            RawTransactionManager txManager = new RawTransactionManager(web3j, credentials, properties.chainId());
            BigInteger gasPrice = web3j.ethGasPrice().send().getGasPrice();
            LOGGER.info("Gas price: {} gasLimit: {}", gasPrice, properties.gasLimit());
            EthSendTransaction transaction = txManager.sendTransaction(
                gasPrice,
                BigInteger.valueOf(properties.gasLimit()),
                properties.registryAddress(),
                data,
                BigInteger.ZERO);
            if (transaction.hasError()) {
                LOGGER.error("Blockchain transaction error: code={} message={} data={}",
                    transaction.getError().getCode(),
                    transaction.getError().getMessage(),
                    transaction.getError().getData());
                throw new IllegalStateException(transaction.getError().getMessage());
            }
            LOGGER.info("Blockchain transaction submitted: txHash={}", transaction.getTransactionHash());
            return Optional.of(transaction.getTransactionHash());
        } catch (Exception exception) {
            LOGGER.error("Failed to submit {} blockchain transaction", functionName, exception);
            throw new IllegalStateException("Could not submit " + functionName + " transaction", exception);
        } finally {
            web3j.shutdown();
        }
    }

    private void validateConfiguration() {
        List<String> missingProperties = new ArrayList<>();
        if (!StringUtils.hasText(properties.rpcUrl())) {
            missingProperties.add("miscobros.blockchain.rpc-url");
        }
        if (!StringUtils.hasText(properties.registryAddress())
            || "0x0000000000000000000000000000000000000000".equalsIgnoreCase(properties.registryAddress())) {
            missingProperties.add("miscobros.blockchain.registry-address");
        }
        if (!StringUtils.hasText(properties.relayerPrivateKey())) {
            missingProperties.add("miscobros.blockchain.relayer-private-key");
        }
        if (!missingProperties.isEmpty()) {
            throw new IllegalStateException(
                "Blockchain is enabled but these properties are not configured: "
                    + String.join(", ", missingProperties));
        }
    }

    private static byte[] hexToBytes(String value) {
        String normalized = value.startsWith("0x") ? value.substring(2) : value;
        if (normalized.length() != 64) {
            throw new IllegalArgumentException("Expected bytes32 hex value");
        }
        byte[] result = new byte[32];
        for (int index = 0; index < result.length; index++) {
            int start = index * 2;
            result[index] = (byte) Integer.parseInt(normalized.substring(start, start + 2), 16);
        }
        return result;
    }
}
