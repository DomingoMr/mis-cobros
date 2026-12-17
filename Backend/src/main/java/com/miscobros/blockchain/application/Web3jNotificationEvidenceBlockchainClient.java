package com.miscobros.blockchain.application;

import com.miscobros.blockchain.config.BlockchainProperties;
import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.datatypes.Function;
import org.web3j.abi.datatypes.Type;
import org.web3j.abi.datatypes.generated.Bytes32;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.Hash;
import org.web3j.crypto.RawTransaction;
import org.web3j.crypto.TransactionEncoder;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameter;
import org.web3j.protocol.core.DefaultBlockParameterName;
import org.web3j.protocol.core.Response;
import org.web3j.protocol.http.HttpService;
import org.web3j.utils.Numeric;

/** RPC adapter. Signing, broadcasting and confirmation are intentionally separate operations. */
@Component
class Web3jNotificationEvidenceBlockchainClient implements NotificationEvidenceBlockchainClient {
    private final BlockchainProperties properties;
    private final int confirmations;
    private final OkHttpClient httpClient;

    @Autowired
    Web3jNotificationEvidenceBlockchainClient(
        BlockchainProperties properties,
        @Value("${miscobros.blockchain.confirmations:1}") int confirmations,
        @Value("${miscobros.blockchain.connect-timeout-ms:3000}") long connectTimeoutMs,
        @Value("${miscobros.blockchain.read-timeout-ms:3000}") long readTimeoutMs
    ) {
        if (confirmations < 1 || connectTimeoutMs < 1 || readTimeoutMs < 1) {
            throw new IllegalArgumentException("Blockchain confirmations and RPC timeouts must be positive");
        }
        this.properties = properties;
        this.confirmations = confirmations;
        this.httpClient = new OkHttpClient.Builder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(connectTimeoutMs + readTimeoutMs, TimeUnit.MILLISECONDS)
            .build();
    }

    Web3jNotificationEvidenceBlockchainClient(BlockchainProperties properties) {
        this(properties, 1, 3000, 3000);
    }

    @Override
    public BigInteger pendingNonce() {
        return rpc("read pending nonce", web3j -> {
            validateChain(web3j);
            return checked(web3j.ethGetTransactionCount(
                properties.relayerFromAddress(), DefaultBlockParameterName.PENDING).send(), "read pending nonce")
                .getTransactionCount();
        });
    }

    @Override
    public PreparedBlockchainTransaction prepare(
        String action, String onchainRecordId, String commitment, BigInteger nonce
    ) {
        if (nonce == null || nonce.signum() < 0) {
            throw new IllegalArgumentException("Blockchain transaction nonce must not be negative");
        }
        Function function = registryFunction(action, onchainRecordId, commitment);
        return rpc("prepare transaction", web3j -> {
            validateChain(web3j);
            var code = checked(web3j.ethGetCode(
                properties.registryAddress(), DefaultBlockParameterName.LATEST).send(), "read registry code").getCode();
            if (code == null || code.equalsIgnoreCase("0x") || code.equalsIgnoreCase("0x0")) {
                throw new IllegalStateException("No contract code at configured blockchain registry address");
            }
            Credentials credentials = Credentials.create(properties.relayerPrivateKey());
            if (!credentials.getAddress().equalsIgnoreCase(properties.relayerFromAddress())) {
                throw new IllegalStateException("Blockchain relayer key does not match configured sender address");
            }
            BigInteger gasPrice = checked(web3j.ethGasPrice().send(), "read gas price").getGasPrice();
            if (gasPrice == null || gasPrice.signum() < 0) {
                throw new IllegalStateException("Invalid gas price returned by blockchain RPC");
            }
            RawTransaction transaction = RawTransaction.createTransaction(
                nonce, gasPrice, BigInteger.valueOf(properties.gasLimit()), properties.registryAddress(),
                BigInteger.ZERO, FunctionEncoder.encode(function));
            byte[] signed = TransactionEncoder.signMessage(transaction, properties.chainId(), credentials);
            return new PreparedBlockchainTransaction(
                Numeric.toHexString(Hash.sha3(signed)), Numeric.toHexString(signed), nonce);
        });
    }

    @Override
    public void broadcast(String rawTransaction, String expectedHash) {
        requireHash(expectedHash);
        if (rawTransaction == null || !rawTransaction.matches("0x(?:[0-9a-fA-F]{2})+")) {
            throw new IllegalArgumentException("Invalid signed blockchain transaction");
        }
        if (!Hash.sha3(rawTransaction).equalsIgnoreCase(expectedHash)) {
            throw new IllegalArgumentException("Signed blockchain transaction does not match its persisted hash");
        }
        rpc("broadcast transaction", web3j -> {
            validateChain(web3j);
            var response = web3j.ethSendRawTransaction(rawTransaction).send();
            if (response.hasError()) {
                String message = String.valueOf(response.getError().getMessage()).toLowerCase(Locale.ROOT);
                if (message.contains("already known") || message.startsWith("known transaction")) {
                    return null;
                }
                if (message.contains("nonce too low")) {
                    throw new IllegalStateException("Blockchain nonce already used; reconcile the persisted transaction");
                }
                throw rejected("broadcast transaction", response);
            }
            if (!expectedHash.equalsIgnoreCase(response.getTransactionHash())) {
                throw new IllegalStateException("Blockchain RPC returned an unexpected transaction hash");
            }
            return null;
        });
    }

    @Override
    public BlockchainReceipt receipt(String transactionHash) {
        requireHash(transactionHash);
        return rpc("read transaction receipt", web3j -> {
            validateChain(web3j);
            var response = checked(web3j.ethGetTransactionReceipt(transactionHash).send(), "read transaction receipt");
            var maybeReceipt = response.getTransactionReceipt();
            if (maybeReceipt.isEmpty()) {
                return pending(null, null);
            }
            var receipt = maybeReceipt.get();
            if (!transactionHash.equalsIgnoreCase(receipt.getTransactionHash())
                || !properties.registryAddress().equalsIgnoreCase(receipt.getTo())
                || !properties.relayerFromAddress().equalsIgnoreCase(receipt.getFrom())) {
                throw new IllegalStateException("Blockchain RPC returned a receipt for an unexpected transaction or sender");
            }
            if (receipt.getBlockNumberRaw() == null || receipt.getBlockHash() == null) {
                return pending(null, null);
            }
            BigInteger blockNumber = receipt.getBlockNumber();
            long storedBlockNumber = blockNumber.longValueExact();
            var canonical = checked(web3j.ethGetBlockByNumber(
                DefaultBlockParameter.valueOf(blockNumber), false).send(), "read canonical receipt block").getBlock();
            if (canonical == null || !receipt.getBlockHash().equalsIgnoreCase(canonical.getHash())) {
                return pending(storedBlockNumber, receipt.getBlockHash());
            }
            BigInteger head = checked(web3j.ethBlockNumber().send(), "read chain head").getBlockNumber();
            if (head.subtract(blockNumber).add(BigInteger.ONE).compareTo(BigInteger.valueOf(confirmations)) < 0) {
                return pending(storedBlockNumber, receipt.getBlockHash());
            }
            if ("0x1".equalsIgnoreCase(receipt.getStatus())) {
                return new BlockchainReceipt(BlockchainReceipt.Status.CONFIRMED,
                    storedBlockNumber, receipt.getBlockHash(), null);
            }
            if ("0x0".equalsIgnoreCase(receipt.getStatus())) {
                return new BlockchainReceipt(BlockchainReceipt.Status.REVERTED,
                    storedBlockNumber, receipt.getBlockHash(), "Transaction reverted on chain");
            }
            throw new IllegalStateException("Blockchain receipt has no supported execution status");
        });
    }

    private static BlockchainReceipt pending(Long blockNumber, String blockHash) {
        return new BlockchainReceipt(BlockchainReceipt.Status.PENDING, blockNumber, blockHash, null);
    }

    private static Function registryFunction(String action, String recordId, String commitment) {
        List<Type> arguments = new ArrayList<>();
        arguments.add(new Bytes32(hexToBytes(recordId)));
        String functionName = switch (action) {
            case "CREATE_CASE_FILE" -> "createCaseFile";
            case "CLOSE_CASE_FILE" -> "closeCaseFile";
            case "CANCEL_CASE_FILE" -> "cancelCaseFile";
            case "REGISTER_NOTIFICATION" -> "registerNotification";
            default -> throw new IllegalArgumentException("Unsupported blockchain action");
        };
        if (!"REGISTER_NOTIFICATION".equals(action)) {
            arguments.add(new Bytes32(hexToBytes(commitment)));
        }
        return new Function(functionName, arguments, List.of());
    }

    private void validateChain(Web3j web3j) throws IOException {
        BigInteger actual = checked(web3j.ethChainId().send(), "read chain ID").getChainId();
        if (!BigInteger.valueOf(properties.chainId()).equals(actual)) {
            throw new IllegalStateException("Blockchain RPC chain ID does not match the configured chain");
        }
    }

    private <T> T rpc(String operation, RpcCall<T> call) {
        validateConfiguration();
        Web3j web3j = Web3j.build(new HttpService(properties.rpcUrl(), httpClient, false));
        try {
            return call.execute(web3j);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not " + operation + "; blockchain RPC unavailable", exception);
        } finally {
            web3j.shutdown();
        }
    }

    private static <T extends Response<?>> T checked(T response, String operation) {
        if (response.hasError()) {
            throw rejected(operation, response);
        }
        return response;
    }

    private static IllegalStateException rejected(String operation, Response<?> response) {
        return new IllegalStateException("Blockchain RPC rejected " + operation + " (code " + response.getError().getCode() + ")");
    }

    private void validateConfiguration() {
        if (!properties.enabled()) throw new IllegalStateException("Blockchain is disabled");
        List<String> missing = new ArrayList<>();
        if (!StringUtils.hasText(properties.rpcUrl())) missing.add("miscobros.blockchain.rpc-url");
        if (!isAddress(properties.registryAddress()) || properties.registryAddress().matches("0x0{40}")) {
            missing.add("miscobros.blockchain.registry-address");
        }
        if (!isAddress(properties.relayerFromAddress())) missing.add("miscobros.blockchain.relayer-from-address");
        if (!StringUtils.hasText(properties.relayerPrivateKey())) missing.add("miscobros.blockchain.relayer-private-key");
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Blockchain configuration requires " + String.join(", ", missing));
        }
        if (properties.chainId() <= 0 || properties.gasLimit() <= 0) {
            throw new IllegalStateException("Blockchain chain ID and gas limit must be positive");
        }
    }

    private static boolean isAddress(String address) {
        return address != null && address.matches("0x[0-9a-fA-F]{40}");
    }

    private static void requireHash(String hash) {
        if (hash == null || !hash.matches("0x[0-9a-fA-F]{64}")) {
            throw new IllegalArgumentException("Expected a 32-byte blockchain transaction hash");
        }
    }

    private static byte[] hexToBytes(String value) {
        if (value == null || !value.matches("0x[0-9a-fA-F]{64}")) {
            throw new IllegalArgumentException("Expected bytes32 hex value");
        }
        return Numeric.hexStringToByteArray(value);
    }

    @FunctionalInterface
    private interface RpcCall<T> {
        T execute(Web3j web3j) throws IOException;
    }
}
