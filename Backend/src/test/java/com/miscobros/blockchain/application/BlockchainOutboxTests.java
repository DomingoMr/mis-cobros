package com.miscobros.blockchain.application;

import com.miscobros.security.RequestIdentity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.miscobros.blockchain.persistence.BlockchainWorkRepository;
import com.miscobros.casefile.api.CreateCaseFileRequest;
import com.miscobros.casefile.application.CaseFileCreationService;
import com.miscobros.casefile.application.CaseFileLifecycleService;
import com.miscobros.casefile.application.NotificationSimulationService;
import com.miscobros.casefile.persistence.CaseFileRepository;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.web3j.crypto.Hash;

@ActiveProfiles("test")
@SpringBootTest(properties = {
    "miscobros.blockchain.enabled=true",
    "miscobros.blockchain.chain-id=31337",
    "miscobros.blockchain.registry-address=0x1111111111111111111111111111111111111111",
    "miscobros.blockchain.relayer-from-address=0x3333333333333333333333333333333333333333",
    "miscobros.blockchain.worker.enabled=false",
    "miscobros.notifications.simulation.enabled=false",
    "miscobros.notifications.recovery.delay-ms=3600000"
})
class BlockchainOutboxTests {
    private static final RequestIdentity TEST_IDENTITY = new RequestIdentity("test-organization", "test-actor", false);
    private static final String BLOCK_HASH = "0x" + "ab".repeat(32);
    @Autowired private CaseFileCreationService creation;
    @Autowired private CaseFileRepository cases;
    @Autowired private BlockchainWorkRepository work;
    @Autowired private BlockchainSubmissionService blockchain;
    @Autowired private CaseFileLifecycleService lifecycle;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager manager;
    @MockitoBean private NotificationEvidenceBlockchainClient client;

    @BeforeEach
    void configureRpc() {
        reset(client);
        when(client.pendingNonce()).thenReturn(BigInteger.ZERO);
        when(client.prepare(anyString(), anyString(), anyString(), any(BigInteger.class)))
            .thenAnswer(invocation -> prepared(invocation.getArgument(1), invocation.getArgument(3)));
        when(client.receipt(anyString())).thenReturn(pending());
    }

    @Test
    void simultaneousWorkersPrepareOneOperationOnlyOnceAndBroadcastTheSameBytes() throws Exception {
        UUID caseId = create();
        UUID operation = operation(caseId, "CREATE_CASE_FILE");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var first = pool.submit(() -> { await(start); blockchain.process(operation); });
            var second = pool.submit(() -> { await(start); blockchain.process(operation); });
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        verify(client, times(1)).prepare(anyString(), anyString(), anyString(), any(BigInteger.class));
        var raw = ArgumentCaptor.forClass(String.class);
        var hash = ArgumentCaptor.forClass(String.class);
        verify(client, org.mockito.Mockito.atLeastOnce()).broadcast(raw.capture(), hash.capture());
        assertThat(raw.getAllValues().stream().distinct()).containsExactly(work.find(operation).orElseThrow().rawTransaction());
        assertThat(hash.getAllValues().stream().distinct()).containsExactly(work.find(operation).orElseThrow().transactionHash());
        assertThat(jdbc.queryForObject("select count(*) from blockchain_transactions where case_file_id = ?",
            Integer.class, caseId)).isEqualTo(1);
    }

    @Test
    void simultaneousCaseFilesReserveDifferentNoncesEvenWhenRpcReturnsTheSamePendingNonce() throws Exception {
        UUID firstId = operation(create(), "CREATE_CASE_FILE");
        UUID secondId = operation(create(), "CREATE_CASE_FILE");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var first = pool.submit(() -> { await(start); blockchain.process(firstId); });
            var second = pool.submit(() -> { await(start); blockchain.process(secondId); });
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        var first = work.find(firstId).orElseThrow();
        var second = work.find(secondId).orElseThrow();
        assertThat(first.rawTransaction()).isNotNull();
        assertThat(second.rawTransaction()).isNotNull();
        assertThat(first.nonce()).isNotEqualTo(second.nonce());
        verify(client, times(2)).prepare(anyString(), anyString(), anyString(), any(BigInteger.class));
    }

    @Test
    void refusesToProcessUnderAnAmbientDatabaseTransaction() {
        UUID operation = operation(create(), "CREATE_CASE_FILE");
        var outer = new TransactionTemplate(manager);
        outer.executeWithoutResult(status -> assertThatThrownBy(() -> blockchain.process(operation))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("outside an existing database transaction"));
        verifyNoInteractions(client);
        assertThat(work.find(operation).orElseThrow().status()).isEqualTo("PENDING");
    }

    @Test
    void receiptReadFailureBeforeFirstBroadcastKeepsPreparedBytesAndDoesNotClaimSubmission() {
        UUID caseId = create();
        UUID operation = operation(caseId, "CREATE_CASE_FILE");
        when(client.receipt(anyString())).thenThrow(new IllegalStateException("RPC unavailable"));
        blockchain.process(operation);
        var item = work.find(operation).orElseThrow();
        assertThat(item.status()).isEqualTo("PREPARED");
        assertThat(item.transactionHash()).isNotNull();
        assertThat(item.rawTransaction()).isNotNull();
        assertThat(cases.findResponseById(caseId).orElseThrow().blockchainStatus()).isEqualTo("PREPARED");
        verify(client, never()).broadcast(anyString(), anyString());
    }

    @Test
    void confirmedRevertOfCloseOrCancelPausesTheCaseAndRequiresReviewBeforeAnotherIdenticalRequest() {
        Set<String> broadcasted = ConcurrentHashMap.newKeySet();
        Map<String, String> actions = new ConcurrentHashMap<>();
        when(client.prepare(anyString(), anyString(), anyString(), any(BigInteger.class))).thenAnswer(invocation -> {
            var transaction = prepared(invocation.getArgument(1), invocation.getArgument(3));
            actions.put(transaction.transactionHash(), invocation.getArgument(0));
            return transaction;
        });
        doAnswer(invocation -> { broadcasted.add(invocation.getArgument(1)); return null; })
            .when(client).broadcast(anyString(), anyString());
        when(client.receipt(anyString())).thenAnswer(invocation -> {
            String hash = invocation.getArgument(0);
            if (!broadcasted.contains(hash)) return pending();
            return new BlockchainReceipt(actions.get(hash).equals("CREATE_CASE_FILE")
                ? BlockchainReceipt.Status.CONFIRMED : BlockchainReceipt.Status.REVERTED, 1L, BLOCK_HASH, null);
        });
        for (String action : List.of("CLOSE_CASE_FILE", "CANCEL_CASE_FILE")) {
            UUID caseId = create();
            blockchain.process(operation(caseId, "CREATE_CASE_FILE"));
            var response = action.equals("CLOSE_CASE_FILE") ? lifecycle.close(caseId) : lifecycle.cancel(caseId);
            assertThat(response.status()).isEqualTo("PAUSED");
            var terminal = work.find(operation(caseId, action)).orElseThrow();
            assertThat(terminal.status()).isEqualTo("FAILED_FINAL");
            assertThat(jdbc.queryForObject("select receipt_block_number from blockchain_transactions where id = ?",
                Long.class, terminal.id())).isEqualTo(1L);
            assertThat(jdbc.queryForObject("select receipt_block_hash from blockchain_transactions where id = ?",
                String.class, terminal.id())).isEqualTo(BLOCK_HASH);
            assertThatThrownBy(() -> {
                if (action.equals("CLOSE_CASE_FILE")) lifecycle.close(caseId); else lifecycle.cancel(caseId);
            }).isInstanceOf(BlockchainSubmissionService.BlockchainSubmissionException.class)
                .hasMessageContaining("reconcile");
            assertThat(cases.findLifecycleStatusById(caseId).orElseThrow().name()).isEqualTo("PAUSED");
        }
    }

    @Test
    void storedConfigurationDriftNeverBroadcastsOrReSignsTheExistingTransaction() {
        UUID operation = operation(create(), "CREATE_CASE_FILE");
        when(client.receipt(anyString())).thenThrow(new IllegalStateException("RPC unavailable"));
        blockchain.process(operation);
        var before = work.find(operation).orElseThrow();
        jdbc.update("update blockchain_transactions set contract_address = ? where id = ?",
            "0x4444444444444444444444444444444444444444", operation);
        clearInvocations(client);
        try {
            blockchain.process(operation);
            var after = work.find(operation).orElseThrow();
            assertThat(after.status()).isEqualTo("FAILED_FINAL");
            assertThat(after.transactionHash()).isEqualTo(before.transactionHash());
            assertThat(after.rawTransaction()).isEqualTo(before.rawTransaction());
            assertThat(after.nonce()).isEqualTo(before.nonce());
            UUID newOperation = operation(create(), "CREATE_CASE_FILE");
            blockchain.process(newOperation);
            var blocked = work.find(newOperation).orElseThrow();
            assertThat(blocked.status()).isEqualTo("FAILED_RETRYABLE");
            assertThat(blocked.rawTransaction()).isNull();
            assertThat(blocked.transactionHash()).isNull();
            verifyNoInteractions(client);
        } finally {
            // Resolve this artificial fixture quarantine so it does not block unrelated test cases.
            jdbc.update("update blockchain_transactions set status = 'CONFIRMED' where id = ?", operation);
        }
    }

    @Test
    void historicalHashWithoutSignedBytesIsOnlyReconciledAndNeverReSigned() {
        UUID operation = operation(create(), "CREATE_CASE_FILE");
        String hash = Hash.sha3String("legacy-" + operation);
        jdbc.update("""
            update blockchain_transactions set status = 'SUBMITTED', tx_hash = ?, operation_key = ?,
              chain_id = 31337, contract_address = ?, from_address = ? where id = ?
            """, hash, "LEGACY:" + operation, "0x1111111111111111111111111111111111111111",
            "0x3333333333333333333333333333333333333333", operation);
        blockchain.process(operation);
        assertThat(work.find(operation).orElseThrow().status()).isEqualTo("SUBMITTED");
        verify(client, never()).prepare(anyString(), anyString(), anyString(), any(BigInteger.class));
        verify(client, never()).broadcast(anyString(), anyString());
        when(client.receipt(hash)).thenReturn(new BlockchainReceipt(BlockchainReceipt.Status.CONFIRMED, 1L, BLOCK_HASH, null));
        blockchain.process(operation);
        assertThat(work.find(operation).orElseThrow().status()).isEqualTo("CONFIRMED");
        assertThat(work.find(operation).orElseThrow().rawTransaction()).isNull();
    }

    @Test
    void lateRpcFailureFromAnotherWorkerDoesNotRegressAConfirmedOperation() throws Exception {
        UUID caseId = create();
        UUID operation = operation(caseId, "CREATE_CASE_FILE");
        blockchain.process(operation); // A durable submitted transaction exists before the competing receipt polls.
        var firstRead = new CountDownLatch(1);
        var releaseFailure = new CountDownLatch(1);
        var reads = new AtomicInteger();
        when(client.receipt(anyString())).thenAnswer(invocation -> {
            if (reads.incrementAndGet() == 1) {
                firstRead.countDown();
                await(releaseFailure);
                throw new IllegalStateException("Late RPC failure");
            }
            return new BlockchainReceipt(BlockchainReceipt.Status.CONFIRMED, 1L, BLOCK_HASH, null);
        });
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> blockchain.process(operation));
            assertThat(firstRead.await(5, TimeUnit.SECONDS)).isTrue();
            try {
                pool.submit(() -> blockchain.process(operation)).get(5, TimeUnit.SECONDS);
            } finally {
                releaseFailure.countDown();
            }
            first.get(5, TimeUnit.SECONDS);
        }
        assertThat(work.find(operation).orElseThrow().status()).isEqualTo("CONFIRMED");
        assertThat(cases.findResponseById(caseId).orElseThrow().blockchainStatus()).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("select status from outbox_events where aggregate_id = ?", String.class, caseId))
            .isEqualTo("CONFIRMED");
    }

    @Test
    void queuedCloseDoesNotRemainClosingWhenItsEarlierNotificationEvidenceReverts() {
        Set<String> broadcasted = ConcurrentHashMap.newKeySet();
        Map<String, String> actions = new ConcurrentHashMap<>();
        var notificationReverted = new AtomicBoolean(false);
        when(client.prepare(anyString(), anyString(), anyString(), any(BigInteger.class))).thenAnswer(invocation -> {
            var transaction = prepared(invocation.getArgument(1), invocation.getArgument(3));
            actions.put(transaction.transactionHash(), invocation.getArgument(0));
            return transaction;
        });
        doAnswer(invocation -> { broadcasted.add(invocation.getArgument(1)); return null; })
            .when(client).broadcast(anyString(), anyString());
        when(client.receipt(anyString())).thenAnswer(invocation -> {
            String hash = invocation.getArgument(0);
            if (!broadcasted.contains(hash)) return pending();
            if (actions.get(hash).equals("REGISTER_NOTIFICATION")) {
                return notificationReverted.get()
                    ? new BlockchainReceipt(BlockchainReceipt.Status.REVERTED, 1L, BLOCK_HASH, "Reverted") : pending();
            }
            return new BlockchainReceipt(BlockchainReceipt.Status.CONFIRMED, 1L, BLOCK_HASH, null);
        });
        UUID caseId = create();
        blockchain.process(operation(caseId, "CREATE_CASE_FILE"));
        UUID scheduleId = jdbc.queryForObject("""
            select id from case_file_notification_schedule
            where case_file_id = ? and sequence_number = 1 and channel = 'EMAIL'
            """, UUID.class, caseId);
        jdbc.update("""
            update case_file_notification_schedule set status = 'SENT', provider = 'MOCK'
            where case_file_id = ? and sequence_number = 1
            """, caseId);
        UUID registration = new TransactionTemplate(manager).execute(ignored -> {
            cases.lockLifecycleStatus(caseId);
            return blockchain.enqueue(caseId, "REGISTER_NOTIFICATION", scheduleId, 1);
        });
        blockchain.process(registration);
        assertThat(work.find(registration).orElseThrow().status()).isEqualTo("SUBMITTED");
        assertThat(lifecycle.close(caseId).status()).isEqualTo("CLOSING");
        UUID closing = operation(caseId, "CLOSE_CASE_FILE");
        assertThat(work.find(closing).orElseThrow().transactionHash()).isNull();

        notificationReverted.set(true);
        blockchain.processCaseFile(caseId);
        assertThat(work.find(registration).orElseThrow().status()).isEqualTo("FAILED_FINAL");
        assertThat(work.find(closing).orElseThrow().status()).isEqualTo("FAILED_FINAL");
        assertThat(work.find(closing).orElseThrow().transactionHash()).isNull();
        assertThat(cases.findLifecycleStatusById(caseId).orElseThrow().name()).isEqualTo("PAUSED");
        verify(client, never()).prepare(eq("CLOSE_CASE_FILE"), anyString(), anyString(), any(BigInteger.class));
        assertThatThrownBy(() -> lifecycle.close(caseId))
            .isInstanceOfAny(NotificationSimulationService.CaseFileBusyException.class,
                BlockchainSubmissionService.BlockchainSubmissionException.class);
    }

    private UUID create() {
        String unique = UUID.randomUUID().toString();
        var request = new CreateCaseFileRequest(
            new CreateCaseFileRequest.CaseFileData("OUTBOX-" + unique, "Prueba", "Prueba", "Expediente ficticio",
                "Datos de prueba", "Equipo de pruebas", "Persona de prueba"),
            new CreateCaseFileRequest.RecipientData("Persona ficticia", "TEST", "Direccion ficticia",
                "recipient@example.invalid", "+34000000000"),
            new CreateCaseFileRequest.SenderData("Entidad ficticia", "Pruebas", "sender@example.invalid", "+34000000000"),
            new CreateCaseFileRequest.CommunicationData("Prueba", "Contenido ficticio", "Prueba", "NORMAL",
                LocalDate.now().plusDays(14)), true);
        return creation.createCaseFile(request, "outbox-" + unique, TEST_IDENTITY).response().id();
    }

    private UUID operation(UUID caseId, String action) {
        return cases.findBlockchainOperation(caseId, action, null).orElseThrow();
    }

    private static PreparedBlockchainTransaction prepared(String recordId, BigInteger nonce) {
        String raw = "0x" + recordId.substring(2) + String.format("%064x", nonce);
        return new PreparedBlockchainTransaction(Hash.sha3(raw), raw, nonce);
    }

    private static BlockchainReceipt pending() {
        return new BlockchainReceipt(BlockchainReceipt.Status.PENDING, null, null, null);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting for competing worker");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
