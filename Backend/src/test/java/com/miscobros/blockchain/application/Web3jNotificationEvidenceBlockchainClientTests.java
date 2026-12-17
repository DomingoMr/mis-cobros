package com.miscobros.blockchain.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miscobros.blockchain.config.BlockchainProperties;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.Hash;
import org.web3j.crypto.SignedRawTransaction;
import org.web3j.crypto.TransactionDecoder;
import org.web3j.protocol.ObjectMapperFactory;

class Web3jNotificationEvidenceBlockchainClientTests {
    private static final String REGISTRY = "0x1111111111111111111111111111111111111111";
    private static final String PRIVATE_KEY = "0x" + "0".repeat(63) + "1";
    private static final String FROM = Credentials.create(PRIVATE_KEY).getAddress();
    private static final String TX_HASH = bytes32("ab");
    private static final String BLOCK_HASH = bytes32("cd");
    private RpcStub stub;

    @AfterEach
    void stopStub() {
        if (stub != null) stub.close();
    }

    @Test
    void disabledBlockchainDoesNotContactRpc() {
        var client = new Web3jNotificationEvidenceBlockchainClient(new BlockchainProperties(
            false, 31337, "", "", "", "", 250000, ""));
        assertThatThrownBy(client::pendingNonce)
            .isInstanceOf(IllegalStateException.class).hasMessage("Blockchain is disabled");
    }

    @Test
    void enabledBlockchainRequiresCompleteConfiguration() {
        var client = new Web3jNotificationEvidenceBlockchainClient(new BlockchainProperties(
            true, 31337, "http://127.0.0.1:8545", "", FROM, PRIVATE_KEY, 250000, ""));
        assertThatThrownBy(() -> client.prepare("CREATE_CASE_FILE", bytes32("01"), bytes32("02"), BigInteger.ZERO))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("miscobros.blockchain.registry-address");
    }

    @Test
    void preparesSignedTransactionWithoutBroadcastingAndPreservesReservedNonce() throws Exception {
        var client = client(1);
        var prepared = client.prepare("CREATE_CASE_FILE", bytes32("01"), bytes32("02"), BigInteger.valueOf(7));
        var decoded = (SignedRawTransaction) TransactionDecoder.decode(prepared.rawTransaction());
        assertThat(decoded.getNonce()).isEqualTo(BigInteger.valueOf(7));
        assertThat(decoded.getChainId()).isEqualTo(31337L);
        assertThat(decoded.getFrom()).isEqualToIgnoringCase(FROM);
        assertThat(decoded.getTo()).isEqualToIgnoringCase(REGISTRY);
        assertThat(prepared.transactionHash()).isEqualTo(Hash.sha3(prepared.rawTransaction()));
        assertThat(prepared.toString()).doesNotContain(prepared.rawTransaction());
        assertThat(stub.methods).doesNotContain("eth_sendRawTransaction");
    }

    @Test
    void notificationEncodingUsesOneBytes32Argument() throws Exception {
        var prepared = client(1).prepare("REGISTER_NOTIFICATION", bytes32("01"), null, BigInteger.ZERO);
        var decoded = TransactionDecoder.decode(prepared.rawTransaction());
        assertThat(decoded.getData().replaceFirst("^0x", "")).hasSize(8 + 64);
    }

    @Test
    void readsPendingNonceRatherThanLatestNonce() throws Exception {
        var client = client(1);
        stub.results.put("eth_getTransactionCount", "0x9");
        assertThat(client.pendingNonce()).isEqualTo(BigInteger.valueOf(9));
        assertThat(stub.requests.getLast().get("params").get(1).asText()).isEqualTo("pending");
    }

    @Test
    void refusesToSignOnWrongChain() throws Exception {
        var client = client(1);
        stub.results.put("eth_chainId", "0x89");
        assertThatThrownBy(() -> client.prepare("CREATE_CASE_FILE", bytes32("01"), bytes32("02"), BigInteger.ZERO))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("chain ID");
        assertThat(stub.methods).doesNotContain("eth_sendRawTransaction");
    }

    @Test
    void refusesToSignWhenRegistryHasNoContractCode() throws Exception {
        var client = client(1);
        stub.results.put("eth_getCode", "0x");
        assertThatThrownBy(() -> client.prepare("CREATE_CASE_FILE", bytes32("01"), bytes32("02"), BigInteger.ZERO))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("No contract code");
    }

    @Test
    void refusesToSignWithMismatchedSender() throws Exception {
        client(1);
        var client = new Web3jNotificationEvidenceBlockchainClient(new BlockchainProperties(
            true, 31337, stub.url(), REGISTRY, "0x2222222222222222222222222222222222222222", PRIVATE_KEY, 250000, ""));
        assertThatThrownBy(() -> client.prepare("CREATE_CASE_FILE", bytes32("01"), bytes32("02"), BigInteger.ZERO))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not match configured sender");
    }

    @Test
    void missingReceiptRemainsPending() throws Exception {
        assertThat(client(1).receipt(TX_HASH).status()).isEqualTo(BlockchainReceipt.Status.PENDING);
    }

    @Test
    void confirmsOnlySuccessfulCanonicalReceipt() throws Exception {
        var client = client(1);
        stub.results.put("eth_getTransactionReceipt", receipt("0x1"));
        var result = client.receipt(TX_HASH);
        assertThat(result.status()).isEqualTo(BlockchainReceipt.Status.CONFIRMED);
        assertThat(result.blockNumber()).isEqualTo(10L);
        assertThat(result.blockHash()).isEqualTo(BLOCK_HASH);
    }

    @Test
    void revertedReceiptIsNotSuccessful() throws Exception {
        var client = client(1);
        stub.results.put("eth_getTransactionReceipt", receipt("0x0"));
        var result = client.receipt(TX_HASH);
        assertThat(result.status()).isEqualTo(BlockchainReceipt.Status.REVERTED);
        assertThat(result.error()).contains("reverted");
    }

    @Test
    void bothSuccessfulAndRevertedReceiptsWaitForRequiredDepth() throws Exception {
        var client = client(2);
        for (String status : List.of("0x1", "0x0")) {
            stub.results.put("eth_getTransactionReceipt", receipt(status));
            assertThat(client.receipt(TX_HASH).status()).isEqualTo(BlockchainReceipt.Status.PENDING);
        }
        stub.results.put("eth_blockNumber", "0xb");
        assertThat(client.receipt(TX_HASH).status()).isEqualTo(BlockchainReceipt.Status.REVERTED);
    }

    @Test
    void reorgedReceiptRemainsPending() throws Exception {
        var client = client(1);
        stub.results.put("eth_getTransactionReceipt", receipt("0x1"));
        stub.results.put("eth_getBlockByNumber", Map.of("hash", bytes32("ef")));
        assertThat(client.receipt(TX_HASH).status()).isEqualTo(BlockchainReceipt.Status.PENDING);
    }

    @Test
    void refusesReceiptWithWrongHashContractOrSender() throws Exception {
        var client = client(1);
        for (String field : List.of("transactionHash", "to", "from")) {
            var receipt = new java.util.HashMap<>(receipt("0x1"));
            receipt.put(field, bytes32("ff"));
            stub.results.put("eth_getTransactionReceipt", receipt);
            assertThatThrownBy(() -> client.receipt(TX_HASH))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("unexpected transaction or sender");
        }
    }

    @Test
    void broadcastsExactlyThePersistedBytesAndAcceptsAlreadyKnownWithoutConfirming() throws Exception {
        var client = client(1);
        var prepared = client.prepare("CREATE_CASE_FILE", bytes32("01"), bytes32("02"), BigInteger.ZERO);
        stub.results.put("eth_sendRawTransaction", prepared.transactionHash());
        client.broadcast(prepared.rawTransaction(), prepared.transactionHash());
        stub.errors.put("eth_sendRawTransaction", "already known");
        client.broadcast(prepared.rawTransaction(), prepared.transactionHash());
        assertThat(stub.requests.stream().filter(req -> "eth_sendRawTransaction".equals(req.get("method").asText()))
            .map(req -> req.get("params").get(0).asText())).containsExactly(prepared.rawTransaction(), prepared.rawTransaction());
        assertThat(client.receipt(prepared.transactionHash()).status()).isEqualTo(BlockchainReceipt.Status.PENDING);
    }

    @Test
    void refusesBroadcastWithHashMismatchBeforeContactingRpc() throws Exception {
        var client = client(1);
        var prepared = client.prepare("REGISTER_NOTIFICATION", bytes32("01"), null, BigInteger.ZERO);
        int before = stub.methods.size();
        assertThatThrownBy(() -> client.broadcast(prepared.rawTransaction(), TX_HASH))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("persisted hash");
        assertThat(stub.methods).hasSize(before);
    }

    @Test
    void nonceTooLowAndUnknownTransactionAreNotTreatedAsConfirmed() throws Exception {
        var client = client(1);
        var prepared = client.prepare("REGISTER_NOTIFICATION", bytes32("01"), null, BigInteger.ZERO);
        for (String message : List.of("nonce too low", "unknown transaction", "insufficient funds")) {
            stub.errors.put("eth_sendRawTransaction", message);
            assertThatThrownBy(() -> client.broadcast(prepared.rawTransaction(), prepared.transactionHash()))
                .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void unexpectedBroadcastHashIsRejected() throws Exception {
        var client = client(1);
        var prepared = client.prepare("REGISTER_NOTIFICATION", bytes32("01"), null, BigInteger.ZERO);
        stub.results.put("eth_sendRawTransaction", TX_HASH);
        assertThatThrownBy(() -> client.broadcast(prepared.rawTransaction(), prepared.transactionHash()))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("unexpected transaction hash");
    }

    @Test
    void timedOutReceiptDoesNotBecomeAConfirmation() throws Exception {
        client(1);
        var client = new Web3jNotificationEvidenceBlockchainClient(properties(), 1, 100, 100);
        stub.handlers.put("eth_getTransactionReceipt", request -> {
            try {
                Thread.sleep(800);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            return receipt("0x1");
        });
        assertThatThrownBy(() -> client.receipt(TX_HASH))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("RPC unavailable");
    }

    private Web3jNotificationEvidenceBlockchainClient client(int confirmations) throws IOException {
        stub = new RpcStub();
        return new Web3jNotificationEvidenceBlockchainClient(properties(), confirmations, 1000, 1000);
    }

    private BlockchainProperties properties() {
        return new BlockchainProperties(true, 31337, stub.url(), REGISTRY, FROM, PRIVATE_KEY, 250000, "");
    }

    private static Map<String, Object> receipt(String status) {
        return Map.of("transactionHash", TX_HASH, "to", REGISTRY, "from", FROM,
            "blockNumber", "0xa", "blockHash", BLOCK_HASH, "status", status);
    }

    private static String bytes32(String lastByte) {
        return "0x" + "0".repeat(62) + lastByte;
    }

    private static final class RpcStub implements AutoCloseable {
        private final ObjectMapper mapper = ObjectMapperFactory.getObjectMapper();
        private final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        private final ExecutorService executor = Executors.newCachedThreadPool();
        private final Map<String, Object> results = new ConcurrentHashMap<>();
        private final Map<String, String> errors = new ConcurrentHashMap<>();
        private final Map<String, Function<JsonNode, Object>> handlers = new ConcurrentHashMap<>();
        private final List<String> methods = new CopyOnWriteArrayList<>();
        private final List<JsonNode> requests = new CopyOnWriteArrayList<>();

        private RpcStub() throws IOException {
            results.put("eth_chainId", "0x7a69");
            results.put("eth_getCode", "0x60006000");
            results.put("eth_gasPrice", "0x3b9aca00");
            results.put("eth_getTransactionCount", "0x0");
            results.put("eth_getBlockByNumber", Map.of("hash", BLOCK_HASH));
            results.put("eth_blockNumber", "0xa");
            server.setExecutor(executor);
            server.createContext("/", exchange -> {
                JsonNode request = mapper.readTree(exchange.getRequestBody());
                String method = request.get("method").asText();
                requests.add(request);
                methods.add(method);
                var response = mapper.createObjectNode();
                response.put("jsonrpc", "2.0");
                response.set("id", request.get("id"));
                if (errors.containsKey(method)) {
                    var error = response.putObject("error");
                    error.put("code", -32000);
                    error.put("message", errors.get(method));
                } else {
                    Object result = handlers.containsKey(method) ? handlers.get(method).apply(request) : results.get(method);
                    response.set("result", mapper.valueToTree(result));
                }
                byte[] bytes = mapper.writeValueAsBytes(response);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                try {
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                } finally {
                    exchange.close();
                }
            });
            server.start();
        }

        private String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        @Override
        public void close() {
            server.stop(0);
            executor.shutdownNow();
        }
    }
}
