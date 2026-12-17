package com.miscobros.casefile.application;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.casefile.api.CaseFileDetailResponse;
import com.miscobros.casefile.domain.CaseFileLifecycleStatus;
import com.miscobros.casefile.persistence.CaseFileRepository;
import com.miscobros.casefile.persistence.NotificationDispatchRecord;
import com.miscobros.notification.application.NotificationChannel;
import com.miscobros.notification.application.NotificationMessage;
import com.miscobros.notification.application.NotificationSendException;
import com.miscobros.notification.application.NotificationSendResult;
import com.miscobros.notification.application.NotificationSender;
import com.miscobros.notification.config.NotificationDeliveryProperties;
import com.miscobros.notification.persistence.NotificationWorkRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class NotificationSimulationService {
    private final CaseFileRepository cases;
    private final NotificationWorkRepository work;
    private final BlockchainSubmissionService blockchain;
    private final NotificationSender sender;
    private final NotificationDeliveryProperties properties;
    private final CaseFileQueryService queries;
    private final TransactionTemplate transactions;
    private final boolean enabled;
    private final int sendingTimeout;
    private final int maxAttempts;

    public NotificationSimulationService(CaseFileRepository cases, NotificationWorkRepository work,
        BlockchainSubmissionService blockchain, NotificationSender sender, NotificationDeliveryProperties properties,
        CaseFileQueryService queries, PlatformTransactionManager manager,
        @Value("${miscobros.notifications.simulation.enabled:false}") boolean enabled,
        @Value("${miscobros.notifications.delivery.sending-timeout-seconds:300}") int sendingTimeout,
        @Value("${miscobros.notifications.delivery.max-attempts:5}") int maxAttempts) {
        this.cases = cases;
        this.work = work;
        this.blockchain = blockchain;
        this.sender = sender;
        this.properties = properties;
        this.queries = queries;
        this.transactions = new TransactionTemplate(manager);
        this.enabled = enabled;
        this.sendingTimeout = Math.max(120, sendingTimeout);
        this.maxAttempts = Math.max(1,maxAttempts);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(initialDelayString="${miscobros.notifications.simulation.initial-delay-ms:15000}",
        fixedDelayString="${miscobros.notifications.simulation.fixed-delay-ms:60000}")
    public void runDueNotificationSimulation() { if (enabled) processDueNotifications(); }

    // Recovery also runs when scheduled delivery is disabled: it never sends a message.
    @Scheduled(initialDelayString="${miscobros.notifications.recovery.delay-ms:5000}",
        fixedDelayString="${miscobros.notifications.recovery.delay-ms:5000}")
    public void recoverPendingEvidence() {
        work.recoverExpired(sendingTimeout);
        if (blockchain.enabled()) for (var batch : work.completedBatches()) {
            transactions.executeWithoutResult(status -> {
                cases.lockLifecycleStatus(batch.caseFileId());
                enqueueEvidence(batch.caseFileId(), batch.sequenceNumber());
            });
        }
    }

    public int processDueNotifications() {
        var batches = work.dueBatches(blockchain.enabled());
        for (var batch : batches) deliver(batch.caseFileId(), batch.sequenceNumber());
        return batches.size();
    }

    public CaseFileDetailResponse simulateNotification(UUID caseId, int sequence) {
        if (sequence < 1) throw new IllegalArgumentException("sequenceNumber must be positive");
        CaseFileDetailResponse before = queries.getCaseFile(caseId);
        if (blockchain.enabled() && !before.blockchainStatus().equals("CONFIRMED"))
            throw new NotificationBlockchainPreconditionException();
        if (!before.status().equals("ACTIVE")) throw new CaseFileBusyException("Only active case files can send notifications");
        if (work.dispatches(caseId, sequence).isEmpty()) throw new IllegalArgumentException("Unknown notification sequence");
        deliver(caseId, sequence);
        return queries.getCaseFile(caseId);
    }

    private void deliver(UUID caseId, int sequence) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Provider calls must run outside an existing database transaction");
        for (NotificationDispatchRecord dispatch : work.dispatches(caseId, sequence)) {
            UUID attempt = UUID.randomUUID();
            boolean claimed = Boolean.TRUE.equals(transactions.execute(status -> {
                if (cases.lockLifecycleStatus(caseId).orElseThrow(CaseFileQueryService.CaseFileNotFoundException::new)
                    != CaseFileLifecycleStatus.ACTIVE) return false;
                if (blockchain.enabled() && !cases.findResponseById(caseId).orElseThrow().blockchainStatus().equals("CONFIRMED")) return false;
                return work.claim(dispatch.scheduleId(), attempt, maxAttempts);
            }));
            if (!claimed) continue;
            if (!properties.delivery().isChannelEnabled(dispatch.channel())) {
                work.skip(dispatch.scheduleId(), attempt);
                continue;
            }
            NotificationSendResult result;
            try {
                result = sender.send(new NotificationMessage(dispatch.caseFileId(), dispatch.scheduleId(), dispatch.sequenceNumber(),
                    dispatch.scheduledDate(), NotificationChannel.valueOf(dispatch.channel()), dispatch.recipientEmail(),
                    dispatch.recipientPhone(), dispatch.caseNumber(), dispatch.subject(), dispatch.senderEmail(), dispatch.senderPhone()));
                if (result == null || result.messageId() == null || result.messageId().isBlank())
                    throw new NotificationSendException("Provider acceptance has no message identifier");
            } catch (RuntimeException error) {
                String outcome = error instanceof NotificationSendException failure ? failure.outcome().name() : "UNKNOWN";
                work.failed(dispatch.scheduleId(), attempt, outcome,
                    outcome.equals("UNKNOWN") ? "Provider acceptance unknown; reconcile before retrying" : "Provider rejected this attempt", maxAttempts);
                continue;
            }
            // Deliberately outside the provider catch: DB failure after acceptance leaves SENDING,
            // recovered as DELIVERY_UNKNOWN, never as an automatic retry.
            work.accepted(dispatch.scheduleId(), attempt, result.provider(), result.messageId());
        }
        transactions.executeWithoutResult(status -> {
            cases.lockLifecycleStatus(caseId);
            enqueueEvidence(caseId, sequence);
        });
        blockchain.processCaseFile(caseId);
    }

    /** Caller holds the case-file lock, including when a lifecycle request queues its final evidence. */
    public void enqueueEvidence(UUID caseId, int sequence) {
        if (!blockchain.enabled() || !cases.allNotificationSchedulesFinal(caseId, sequence)
            || !cases.hasSentNotificationChannel(caseId, sequence)) return;
        List<NotificationDispatchRecord> dispatches = work.dispatches(caseId, sequence);
        if (cases.findBlockchainOperation(caseId, "REGISTER_NOTIFICATION", sequence).isEmpty()) {
            blockchain.enqueue(caseId, "REGISTER_NOTIFICATION", dispatches.getFirst().scheduleId(), sequence);
            cases.insertAudit(UUID.randomUUID(), caseId, "NOTIFICATION_ACCEPTED_BY_PROVIDER",
                Map.of("sequenceNumber", Integer.toString(sequence)));
        }
    }

    public void enqueueCompletedEvidence(UUID caseId) {
        for (int sequence : cases.findNotificationScheduleByCaseFileId(caseId).stream()
            .map(record -> record.sequenceNumber()).distinct().toList()) enqueueEvidence(caseId, sequence);
    }

    public static class NotificationBlockchainPreconditionException extends RuntimeException { }
    public static class CaseFileBusyException extends RuntimeException {
        public CaseFileBusyException(String message) { super(message); }
    }
}
