package com.miscobros.casefile;

import com.miscobros.security.RequestIdentity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.miscobros.blockchain.application.BlockchainReceipt;
import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.blockchain.application.NotificationEvidenceBlockchainClient;
import com.miscobros.blockchain.application.PreparedBlockchainTransaction;
import com.miscobros.blockchain.persistence.BlockchainWorkRepository;
import com.miscobros.casefile.api.CreateCaseFileRequest;
import com.miscobros.casefile.application.CaseFileCreationService;
import com.miscobros.casefile.application.CaseFileLifecycleService;
import com.miscobros.casefile.application.CaseFileQueryService;
import com.miscobros.casefile.application.NotificationSimulationService;
import com.miscobros.notification.application.NotificationChannel;
import com.miscobros.notification.application.NotificationMessage;
import com.miscobros.notification.application.NotificationSendException;
import com.miscobros.notification.application.NotificationSendResult;
import com.miscobros.notification.application.NotificationSender;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Real SQL transactions and row claims; external effects are deterministic test doubles. */
@ActiveProfiles("test")
@SpringBootTest(properties = {
    "miscobros.blockchain.enabled=true",
    "miscobros.blockchain.chain-id=31337",
    "miscobros.blockchain.registry-address=0x5FbDB2315678afecb367f032d93F642f64180aa3",
    "miscobros.blockchain.relayer-from-address=0xf39Fd6e51aad88F6F4ce6aB8827279cffFb92266",
    "miscobros.blockchain.worker.enabled=false",
    "miscobros.notifications.recovery.delay-ms=3600000",
    "miscobros.notifications.simulation.enabled=false",
    "miscobros.notifications.delivery.enabled-channels=EMAIL,SMS",
    "miscobros.notifications.delivery.email-enabled=true",
    "miscobros.notifications.delivery.sms-enabled=true"
})
class NotificationReliabilityTests {
    private static final RequestIdentity TEST_IDENTITY = new RequestIdentity("test-organization", "test-actor", false);
    private static final BlockchainReceipt PENDING = new BlockchainReceipt(BlockchainReceipt.Status.PENDING, null, null, null);
    @Autowired private CaseFileCreationService creation;
    @Autowired private CaseFileQueryService queries;
    @Autowired private CaseFileLifecycleService lifecycle;
    @Autowired private NotificationSimulationService notifications;
    @Autowired private BlockchainSubmissionService blockchain;
    @Autowired private BlockchainWorkRepository blockchainWork;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private NotificationEvidenceBlockchainClient client;
    @MockitoBean private NotificationSender sender;
    private final Map<String, BlockchainReceipt.Status> mined = new ConcurrentHashMap<>();

    @BeforeEach
    void configureMockedExternalSystems() {
        mined.clear();
        when(client.pendingNonce()).thenReturn(BigInteger.ZERO);
        when(client.prepare(anyString(), anyString(), anyString(), any(BigInteger.class))).thenAnswer(invocation -> {
            BigInteger nonce = invocation.getArgument(3);
            String hash = "0x" + String.format("%064x", nonce.add(BigInteger.ONE));
            String raw = "0xf0" + hash.substring(2);
            return new PreparedBlockchainTransaction(hash, raw, nonce);
        });
        when(client.receipt(anyString())).thenAnswer(invocation -> {
            BlockchainReceipt.Status status = mined.get(invocation.getArgument(0));
            return status == null ? PENDING : new BlockchainReceipt(status, 42L, "0x" + "11".repeat(32), null);
        });
        doAnswer(invocation -> {
            mined.put(invocation.getArgument(1), BlockchainReceipt.Status.CONFIRMED);
            return null;
        }).when(client).broadcast(anyString(), anyString());
        doAnswer(invocation -> {
            NotificationMessage message = invocation.getArgument(0);
            return accepted(message);
        }).when(sender).send(any());
    }

    @Test
    void signedTransactionAndSubmittedStateAreCommittedBeforeTheFirstBroadcast() {
        UUID caseId = createPendingCase();
        UUID operation = operation(caseId, "CREATE_CASE_FILE");
        AtomicBoolean observedCommittedState = new AtomicBoolean();
        doAnswer(invocation -> {
            String raw = invocation.getArgument(0);
            String hash = invocation.getArgument(1);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            var persisted = jdbc.queryForMap("select status, tx_hash, signed_raw_transaction from blockchain_transactions where id = ?", operation);
            assertThat(persisted.get("status")).isEqualTo("SUBMITTED");
            assertThat(persisted.get("tx_hash")).isEqualTo(hash);
            assertThat(persisted.get("signed_raw_transaction")).isEqualTo(raw);
            observedCommittedState.set(true);
            mined.put(hash, BlockchainReceipt.Status.CONFIRMED);
            return null;
        }).when(client).broadcast(anyString(), anyString());

        blockchain.process(operation);

        assertThat(observedCommittedState).isTrue();
        assertThat(operationStatus(operation)).isEqualTo("CONFIRMED");
        assertThat(queries.getCaseFile(caseId).blockchainStatus()).isEqualTo("CONFIRMED");
    }

    @Test
    void missingReceiptNeverMeansConfirmed() {
        UUID caseId = createPendingCase();
        UUID operation = operation(caseId, "CREATE_CASE_FILE");
        doNothing().when(client).broadcast(anyString(), anyString());

        blockchain.process(operation);

        assertThat(operationStatus(operation)).isEqualTo("SUBMITTED");
        assertThat(queries.getCaseFile(caseId).blockchainStatus()).isEqualTo("SUBMITTED");
        assertThat(jdbc.queryForObject("select confirmed_at from blockchain_transactions where id = ?", Object.class, operation)).isNull();
        assertThatThrownBy(() -> notifications.simulateNotification(caseId, 1))
                .isInstanceOf(NotificationSimulationService.NotificationBlockchainPreconditionException.class);
        verifyNoInteractions(sender);
    }

    @Test
    void lostBroadcastResponseIsRecoveredFromItsReceiptWithoutPreparingOrSendingAgain() {
        UUID caseId = createPendingCase();
        UUID operation = operation(caseId, "CREATE_CASE_FILE");
        doAnswer(invocation -> {
            mined.put(invocation.getArgument(1), BlockchainReceipt.Status.CONFIRMED);
            throw new IllegalStateException("Synthetic timeout after node acceptance");
        }).when(client).broadcast(anyString(), anyString());
        blockchain.process(operation);
        String hash = transactionHash(operation);
        assertThat(operationStatus(operation)).isEqualTo("SUBMITTED");

        blockchain.process(operation);

        assertThat(operationStatus(operation)).isEqualTo("CONFIRMED");
        assertThat(transactionHash(operation)).isEqualTo(hash);
        verify(client, times(1)).prepare(eq("CREATE_CASE_FILE"), anyString(), anyString(), any(BigInteger.class));
        verify(client, times(1)).broadcast(anyString(), eq(hash));
    }

    @Test
    void uncertainUnminedTransactionIsRetriedWithExactlyTheSameSignedBytes() {
        UUID caseId = createPendingCase();
        UUID operation = operation(caseId, "CREATE_CASE_FILE");
        AtomicInteger broadcasts = new AtomicInteger();
        doAnswer(invocation -> {
            if (broadcasts.incrementAndGet() == 1) throw new IllegalStateException("Synthetic RPC outage");
            mined.put(invocation.getArgument(1), BlockchainReceipt.Status.CONFIRMED);
            return null;
        }).when(client).broadcast(anyString(), anyString());
        blockchain.process(operation);
        var before = jdbc.queryForMap("select tx_hash, signed_raw_transaction from blockchain_transactions where id = ?", operation);
        jdbc.update("update blockchain_transactions set next_attempt_at = ? where id = ?", java.time.OffsetDateTime.now().minusMinutes(1), operation);
        assertThat(blockchainWork.dueIds(1000)).contains(operation);

        blockchain.process(operation);

        assertThat(operationStatus(operation)).isEqualTo("CONFIRMED");
        verify(client, times(1)).prepare(eq("CREATE_CASE_FILE"), anyString(), anyString(), any(BigInteger.class));
        verify(client, times(2)).broadcast((String) before.get("signed_raw_transaction"), (String) before.get("tx_hash"));
    }

    @Test
    void revertedTransactionIsTerminalAndCannotBeRebroadcast() {
        UUID caseId = createPendingCase();
        UUID operation = operation(caseId, "CREATE_CASE_FILE");
        doAnswer(invocation -> {
            mined.put(invocation.getArgument(1), BlockchainReceipt.Status.REVERTED);
            return null;
        }).when(client).broadcast(anyString(), anyString());

        blockchain.process(operation);
        blockchain.process(operation);

        assertThat(operationStatus(operation)).isEqualTo("FAILED_FINAL");
        assertThat(queries.getCaseFile(caseId).blockchainStatus()).isEqualTo("FAILED_FINAL");
        verify(client, times(1)).broadcast(anyString(), anyString());
    }

    @Test
    void blockchainFailureAfterProviderAcceptanceIsRetriedWithoutSendingTheMessagesAgain() {
        UUID caseId = createConfirmedCase();
        doAnswer(invocation -> {
            throw new IllegalStateException("Synthetic blockchain outage after provider acceptance");
        }).when(client).broadcast(anyString(), anyString());

        notifications.simulateNotification(caseId, 1);
        UUID operation = operation(caseId, "REGISTER_NOTIFICATION");
        String originalHash = transactionHash(operation);
        assertThat(operationStatus(operation)).isEqualTo("SUBMITTED");
        assertThat(channelStatus(caseId, "EMAIL")).isEqualTo("SENT");
        assertThat(channelStatus(caseId, "SMS")).isEqualTo("SENT");
        notifications.recoverPendingEvidence();
        doAnswer(invocation -> {
            mined.put(invocation.getArgument(1), BlockchainReceipt.Status.CONFIRMED);
            return null;
        }).when(client).broadcast(anyString(), anyString());

        blockchain.process(operation);

        assertThat(operationStatus(operation)).isEqualTo("CONFIRMED");
        assertThat(transactionHash(operation)).isEqualTo(originalHash);
        assertThat(operationCount(caseId, "REGISTER_NOTIFICATION")).isEqualTo(1);
        verify(sender, times(2)).send(any());
    }

    @Test
    void aRateLimitedSmsRetriesOnlyThatChannelAfterBackoff() {
        UUID caseId = createConfirmedCase();
        AtomicInteger emails = new AtomicInteger();
        AtomicInteger sms = new AtomicInteger();
        doAnswer(invocation -> {
            NotificationMessage message = invocation.getArgument(0);
            if (message.channel() == NotificationChannel.EMAIL) emails.incrementAndGet();
            else if (sms.incrementAndGet() == 1) throw new NotificationSendException("Synthetic 429",
                    NotificationSendException.Outcome.RETRYABLE_REJECTION);
            return accepted(message);
        }).when(sender).send(any());
        notifications.simulateNotification(caseId, 1);
        assertThat(channelStatus(caseId, "EMAIL")).isEqualTo("SENT");
        assertThat(channelStatus(caseId, "SMS")).isEqualTo("FAILED_RETRYABLE");
        assertThat(operationCount(caseId, "REGISTER_NOTIFICATION")).isZero();
        notifications.simulateNotification(caseId, 1);
        assertThat(sms).hasValue(1);
        jdbc.update("update case_file_notification_schedule set next_attempt_at = ? where case_file_id = ? and channel = 'SMS'",
                java.time.OffsetDateTime.now().minusMinutes(1), caseId);

        notifications.simulateNotification(caseId, 1);

        assertThat(emails).hasValue(1);
        assertThat(sms).hasValue(2);
        assertThat(channelStatus(caseId, "SMS")).isEqualTo("SENT");
        assertThat(operationCount(caseId, "REGISTER_NOTIFICATION")).isEqualTo(1);
        assertThat(operationStatus(operation(caseId, "REGISTER_NOTIFICATION"))).isEqualTo("CONFIRMED");
    }

    @Test
    void acceptedEmailKeepsItsEvidenceWhenSmsIsPermanentlyRejected() {
        UUID caseId = createConfirmedCase();
        doAnswer(invocation -> {
            NotificationMessage message = invocation.getArgument(0);
            if (message.channel() == NotificationChannel.SMS) {
                throw new NotificationSendException("Synthetic permanent rejection",
                        NotificationSendException.Outcome.PERMANENT_REJECTION);
            }
            return accepted(message);
        }).when(sender).send(any());

        var result = notifications.simulateNotification(caseId, 1);

        assertThat(channelStatus(caseId, "EMAIL")).isEqualTo("SENT");
        assertThat(channelStatus(caseId, "SMS")).isEqualTo("FAILED_FINAL");
        assertThat(result.notificationSchedule().getFirst().status()).isEqualTo("FAILED_FINAL");
        assertThat(result.completedNotifications()).isZero();
        assertThat(result.pendingNotifications()).isZero();
        assertThat(jdbc.queryForObject("""
                select provider_message_id from case_file_notification_schedule
                where case_file_id = ? and sequence_number = 1 and channel = 'EMAIL'
                """, String.class, caseId)).startsWith("mock-");
        assertThat(operationCount(caseId, "REGISTER_NOTIFICATION")).isEqualTo(1);
        assertThat(operationStatus(operation(caseId, "REGISTER_NOTIFICATION"))).isEqualTo("CONFIRMED");

        notifications.simulateNotification(caseId, 1);
        notifications.recoverPendingEvidence();
        blockchain.processCaseFile(caseId);

        assertThat(operationCount(caseId, "REGISTER_NOTIFICATION")).isEqualTo(1);
        verify(sender, times(2)).send(argThat(message -> message.caseFileId().equals(caseId)));
    }

    @Test
    void unknownProviderAcceptanceIsNotAutomaticallyRetriedAndBlocksClosing() {
        UUID caseId = createConfirmedCase();
        doAnswer(invocation -> {
            NotificationMessage message = invocation.getArgument(0);
            if (message.caseFileId().equals(caseId) && message.channel() == NotificationChannel.EMAIL)
                throw new NotificationSendException("Synthetic timeout");
            return accepted(message);
        }).when(sender).send(any());

        notifications.simulateNotification(caseId, 1);
        notifications.simulateNotification(caseId, 1);
        notifications.processDueNotifications();
        notifications.recoverPendingEvidence();

        assertThat(channelStatus(caseId, "EMAIL")).isEqualTo("DELIVERY_UNKNOWN");
        assertThat(channelStatus(caseId, "SMS")).isEqualTo("SENT");
        assertThat(operationCount(caseId, "REGISTER_NOTIFICATION")).isZero();
        verify(sender, times(2)).send(argThat(message -> message.caseFileId().equals(caseId)));
        assertThatThrownBy(() -> lifecycle.close(caseId)).isInstanceOf(NotificationSimulationService.CaseFileBusyException.class);
    }

    @Test
    void interruptedSendingIsRecoveredAsUnknownRatherThanEligibleForAnotherSend() {
        UUID caseId = createConfirmedCase();
        jdbc.update("""
                update case_file_notification_schedule set status = 'SENDING', attempt_id = ?, attempts = 1,
                delivery_started_at = ? where case_file_id = ? and channel = 'EMAIL'
                """, UUID.randomUUID(), java.time.OffsetDateTime.now().minusMinutes(10), caseId);

        notifications.recoverPendingEvidence();
        notifications.simulateNotification(caseId, 1);

        assertThat(channelStatus(caseId, "EMAIL")).isEqualTo("DELIVERY_UNKNOWN");
        verify(sender, times(1)).send(any());
    }

    @Test
    void concurrentRequestsForTheSameSequenceSendEachChannelAndQueueEvidenceOnlyOnce() throws Exception {
        UUID caseId = createConfirmedCase();
        CountDownLatch emailStarted = new CountDownLatch(1);
        CountDownLatch releaseEmail = new CountDownLatch(1);
        AtomicInteger emails = new AtomicInteger();
        AtomicInteger sms = new AtomicInteger();
        doAnswer(invocation -> {
            NotificationMessage message = invocation.getArgument(0);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(channelStatus(caseId, message.channel().name())).isEqualTo("SENDING");
            if (message.channel() == NotificationChannel.EMAIL) {
                emails.incrementAndGet();
                emailStarted.countDown();
                if (!releaseEmail.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test release timed out");
            } else sms.incrementAndGet();
            return accepted(message);
        }).when(sender).send(any());
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> notifications.simulateNotification(caseId, 1));
            assertThat(emailStarted.await(5, TimeUnit.SECONDS)).isTrue();
            var second = executor.submit(() -> notifications.simulateNotification(caseId, 1));
            second.get(5, TimeUnit.SECONDS);
            releaseEmail.countDown();
            first.get(5, TimeUnit.SECONDS);
        } finally {
            releaseEmail.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }

        assertThat(emails).hasValue(1);
        assertThat(sms).hasValue(1);
        assertThat(operationCount(caseId, "REGISTER_NOTIFICATION")).isEqualTo(1);
        assertThat(operationStatus(operation(caseId, "REGISTER_NOTIFICATION"))).isEqualTo("CONFIRMED");
    }

    @Test
    void closingPersistsItsIntentDuringAnRpcOutageAndBecomesClosedOnlyAfterConfirmation() {
        UUID caseId = createConfirmedCase();
        doAnswer(invocation -> {
            throw new IllegalStateException("Synthetic close RPC outage");
        }).when(client).broadcast(anyString(), anyString());

        var pendingClose = lifecycle.close(caseId);
        UUID closeOperation = operation(caseId, "CLOSE_CASE_FILE");
        String originalHash = transactionHash(closeOperation);
        assertThat(pendingClose.status()).isEqualTo("CLOSING");
        assertThat(operationStatus(closeOperation)).isEqualTo("SUBMITTED");
        lifecycle.close(caseId);
        assertThat(operationCount(caseId, "CLOSE_CASE_FILE")).isEqualTo(1);
        mined.put(originalHash, BlockchainReceipt.Status.CONFIRMED);

        blockchain.process(closeOperation);

        assertThat(queries.getCaseFile(caseId).status()).isEqualTo("CLOSED");
        assertThat(transactionHash(closeOperation)).isEqualTo(originalHash);
        verify(client, times(1)).prepare(eq("CLOSE_CASE_FILE"), anyString(), anyString(), any(BigInteger.class));
    }

    private UUID createPendingCase() {
        String suffix = UUID.randomUUID().toString();
        var request = new CreateCaseFileRequest(
                new CreateCaseFileRequest.CaseFileData("RELIABILITY-" + suffix, "Test", "Test", "Synthetic subject",
                        "Synthetic description", "Synthetic unit", "Synthetic person"),
                new CreateCaseFileRequest.RecipientData("Synthetic recipient", "TEST", "Synthetic address",
                        "recipient@example.invalid", "+34000000000"),
                new CreateCaseFileRequest.SenderData("Synthetic sender", "Synthetic unit", "sender@example.invalid", "+34000000000"),
                new CreateCaseFileRequest.CommunicationData("Synthetic title", "Synthetic body", "Test", "NORMAL", LocalDate.now()), true);
        return creation.createCaseFile(request, "reliability-" + suffix, TEST_IDENTITY).response().id();
    }

    private UUID createConfirmedCase() {
        UUID caseId = createPendingCase();
        blockchain.process(operation(caseId, "CREATE_CASE_FILE"));
        assertThat(queries.getCaseFile(caseId).blockchainStatus()).isEqualTo("CONFIRMED");
        return caseId;
    }

    private UUID operation(UUID caseId, String action) {
        return jdbc.queryForObject("select id from blockchain_transactions where case_file_id = ? and action = ?", UUID.class, caseId, action);
    }

    private String transactionHash(UUID operation) {
        return jdbc.queryForObject("select tx_hash from blockchain_transactions where id = ?", String.class, operation);
    }

    private String operationStatus(UUID operation) {
        return jdbc.queryForObject("select status from blockchain_transactions where id = ?", String.class, operation);
    }

    private int operationCount(UUID caseId, String action) {
        return jdbc.queryForObject("select count(*) from blockchain_transactions where case_file_id = ? and action = ?", Integer.class, caseId, action);
    }

    private String channelStatus(UUID caseId, String channel) {
        return jdbc.queryForObject("select status from case_file_notification_schedule where case_file_id = ? and sequence_number = 1 and channel = ?",
                String.class, caseId, channel);
    }

    private static NotificationSendResult accepted(NotificationMessage message) {
        return new NotificationSendResult("MOCK", "mock-" + message.scheduleId());
    }
}
