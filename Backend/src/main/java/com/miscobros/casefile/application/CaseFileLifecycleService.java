package com.miscobros.casefile.application;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.casefile.api.CaseFileDetailResponse;
import com.miscobros.casefile.domain.CaseFileLifecycleStatus;
import com.miscobros.casefile.persistence.CaseFileRepository;
import com.miscobros.notification.persistence.NotificationWorkRepository;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CaseFileLifecycleService {
    private final CaseFileRepository repository;
    private final CaseFileQueryService queries;
    private final BlockchainSubmissionService blockchain;
    private final NotificationSimulationService notifications;
    private final NotificationWorkRepository delivery;
    private final TransactionTemplate transactions;

    public CaseFileLifecycleService(CaseFileRepository repository, CaseFileQueryService queries,
        BlockchainSubmissionService blockchain, NotificationSimulationService notifications,
        NotificationWorkRepository delivery, PlatformTransactionManager manager) {
        this.repository = repository;
        this.queries = queries;
        this.blockchain = blockchain;
        this.notifications = notifications;
        this.delivery = delivery;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    public CaseFileDetailResponse pause(UUID id) { return transition(id, CaseFileLifecycleStatus.PAUSED); }
    public CaseFileDetailResponse resume(UUID id) { return transition(id, CaseFileLifecycleStatus.ACTIVE); }
    public CaseFileDetailResponse close(UUID id) { return transition(id, CaseFileLifecycleStatus.CLOSED); }
    public CaseFileDetailResponse cancel(UUID id) { return transition(id, CaseFileLifecycleStatus.CANCELLED); }

    private CaseFileDetailResponse transition(UUID id, CaseFileLifecycleStatus target) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Lifecycle processing must run outside an existing database transaction");
        transactions.executeWithoutResult(status -> {
            CaseFileLifecycleStatus current = repository.lockLifecycleStatus(id)
                .orElseThrow(CaseFileQueryService.CaseFileNotFoundException::new);
            boolean terminal = target == CaseFileLifecycleStatus.CLOSED || target == CaseFileLifecycleStatus.CANCELLED;
            CaseFileLifecycleStatus requested = target == CaseFileLifecycleStatus.CLOSED ? CaseFileLifecycleStatus.CLOSING
                : CaseFileLifecycleStatus.CANCELLING;
            if (current == target || (terminal && current == requested)) return;
            boolean allowed = target == CaseFileLifecycleStatus.ACTIVE ? current == CaseFileLifecycleStatus.PAUSED
                : target == CaseFileLifecycleStatus.PAUSED ? current == CaseFileLifecycleStatus.ACTIVE
                : current == CaseFileLifecycleStatus.ACTIVE || current == CaseFileLifecycleStatus.PAUSED;
            if (!allowed) throw new InvalidCaseFileLifecycleTransitionException(current, target);
            if (terminal && delivery.hasUncertainOrSending(id)) throw new NotificationSimulationService.CaseFileBusyException(
                "A provider operation is in progress or requires reconciliation before closing the case file");
            if (terminal && blockchain.enabled()) {
                if (blockchain.hasFailedNotifications(id)) throw new NotificationSimulationService.CaseFileBusyException(
                    "A previous notification evidence operation failed definitively; reconciliation required");
                if (!queries.getCaseFile(id).blockchainStatus().equals("CONFIRMED"))
                    throw new NotificationSimulationService.NotificationBlockchainPreconditionException();
                notifications.enqueueCompletedEvidence(id);
                blockchain.enqueue(id, target == CaseFileLifecycleStatus.CLOSED ? "CLOSE_CASE_FILE" : "CANCEL_CASE_FILE", null, null);
                repository.updateLifecycleStatus(id, requested);
            } else repository.updateLifecycleStatus(id, target);
            repository.insertAudit(UUID.randomUUID(), id, "CASE_FILE_" + target + "_REQUESTED",
                Map.of("from", current.name(), "to", target.name()));
        });
        blockchain.processCaseFile(id);
        return queries.getCaseFile(id);
    }

    public static class InvalidCaseFileLifecycleTransitionException extends RuntimeException {
        private final CaseFileLifecycleStatus currentStatus;
        private final CaseFileLifecycleStatus targetStatus;
        InvalidCaseFileLifecycleTransitionException(CaseFileLifecycleStatus currentStatus, CaseFileLifecycleStatus targetStatus) {
            this.currentStatus = currentStatus;
        this.targetStatus = targetStatus;
        }
        public CaseFileLifecycleStatus currentStatus() { return currentStatus; }
        public CaseFileLifecycleStatus targetStatus() { return targetStatus; }
    }
}
