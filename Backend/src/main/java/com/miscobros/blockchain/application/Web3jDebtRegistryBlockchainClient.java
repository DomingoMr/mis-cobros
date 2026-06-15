package com.miscobros.blockchain.application;

import com.miscobros.blockchain.config.BlockchainProperties;
import java.math.BigInteger;
import java.util.List;
import java.util.Optional;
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
class Web3jDebtRegistryBlockchainClient implements DebtRegistryBlockchainClient {
    private final BlockchainProperties properties;

    Web3jDebtRegistryBlockchainClient(BlockchainProperties properties) {
        this.properties = properties;
    }

    @Override
    public Optional<String> createDebt(String onchainDebtId, String commitment) {
        return sendDebtRegistryTransaction("createDebt", onchainDebtId, commitment);
    }

    @Override
    public Optional<String> closeDebt(String onchainDebtId, String closingCommitment) {
        return sendDebtRegistryTransaction("closeDebt", onchainDebtId, closingCommitment);
    }

    @Override
    public Optional<String> cancelDebt(String onchainDebtId, String cancellationCommitment) {
        return sendDebtRegistryTransaction("cancelDebt", onchainDebtId, cancellationCommitment);
    }

    private Optional<String> sendDebtRegistryTransaction(String functionName, String onchainDebtId, String commitment) {
        if (!isConfigured()) {
            return Optional.empty();
        }

        Web3j web3j = Web3j.build(new HttpService(properties.rpcUrl()));
        try {
            Function function = new Function(
                functionName,
                List.of(new Bytes32(hexToBytes(onchainDebtId)), new Bytes32(hexToBytes(commitment))),
                List.of());
            String data = FunctionEncoder.encode(function);
            Credentials credentials = Credentials.create(properties.relayerPrivateKey());
            RawTransactionManager txManager = new RawTransactionManager(web3j, credentials, properties.chainId());
            BigInteger gasPrice = web3j.ethGasPrice().send().getGasPrice();
            EthSendTransaction transaction = txManager.sendTransaction(
                gasPrice,
                BigInteger.valueOf(properties.gasLimit()),
                properties.debtRegistryAddress(),
                data,
                BigInteger.ZERO);
            if (transaction.hasError()) {
                throw new IllegalStateException(transaction.getError().getMessage());
            }
            return Optional.of(transaction.getTransactionHash());
        } catch (Exception exception) {
            throw new IllegalStateException("Could not submit " + functionName + " transaction", exception);
        } finally {
            web3j.shutdown();
        }
    }

    private boolean isConfigured() {
        return properties.enabled()
            && StringUtils.hasText(properties.rpcUrl())
            && StringUtils.hasText(properties.debtRegistryAddress())
            && StringUtils.hasText(properties.relayerPrivateKey())
            && !"0x0000000000000000000000000000000000000000".equalsIgnoreCase(properties.debtRegistryAddress());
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
