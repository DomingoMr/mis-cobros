package com.miscobros.blockchain.application;

import com.miscobros.blockchain.config.BlockchainProperties;
import com.miscobros.blockchain.persistence.BlockchainWorkItem;
import com.miscobros.blockchain.persistence.BlockchainWorkRepository;
import com.miscobros.casefile.application.CaseFileQueryService;
import com.miscobros.casefile.persistence.CaseFileRepository;
import java.math.BigInteger;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Signed transaction outbox: persist before broadcast, reconcile before retransmitting. */
@Service
public class BlockchainSubmissionService {
    private static final Logger LOG = LoggerFactory.getLogger(BlockchainSubmissionService.class);
    private final CaseFileRepository cases;
    private final BlockchainWorkRepository work;
    private final NotificationEvidenceBlockchainClient client;
    private final BlockchainProperties properties;
    private final TransactionTemplate transactions;
    private final boolean workerEnabled;

    public BlockchainSubmissionService(CaseFileRepository cases, BlockchainWorkRepository work,
        NotificationEvidenceBlockchainClient client, BlockchainProperties properties,
        PlatformTransactionManager manager, @Value("${miscobros.blockchain.worker.enabled:true}") boolean workerEnabled) {
        this.cases = cases;
        this.work = work;
        this.client = client;
        this.properties = properties;
        this.transactions = new TransactionTemplate(manager);
        this.workerEnabled = workerEnabled;
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(fixedDelayString = "${miscobros.blockchain.worker.delay-ms:5000}",
        initialDelayString = "${miscobros.blockchain.worker.initial-delay-ms:5000}")
    public void runPending() {
        if (properties.enabled() && workerEnabled) for (UUID id : work.dueIds(20)) process(id);
    }

    public void submitCreateCaseFileIfConfigured(UUID caseId) { processCaseFile(caseId); }
    public void processCaseFile(UUID caseId) {
        if (properties.enabled()) for (UUID id : work.caseIds(caseId)) process(id);
    }

    /** Caller holds the case-file row lock and owns the transaction. */
    public UUID enqueue(UUID caseId, String action, UUID scheduleId, Integer sequence) {
        var existing = cases.findBlockchainOperation(caseId, action, sequence);
        if (existing.isPresent()) {
            if (work.find(existing.get()).orElseThrow().status().equals("FAILED_FINAL"))
                throw new BlockchainSubmissionException("Operation failed definitively; reconcile it before requesting it again");
            return existing.get();
        }
        return existing.orElseGet(() -> {
            UUID id = UUID.randomUUID();
            cases.insertBlockchainTransaction(id, caseId, action, scheduleId, sequence);
            return id;
        });
    }
    public boolean hasUnfinishedNotifications(UUID caseId) { return work.hasUnfinishedNotifications(caseId); }
    public boolean hasFailedNotifications(UUID caseId) { return work.hasFailedNotifications(caseId); }
    public boolean enabled() { return properties.enabled(); }

    public void process(UUID id) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Blockchain processing must run outside an existing database transaction");
        if (!properties.enabled()) return;
        BlockchainWorkItem initial = work.find(id).orElse(null);
        if (initial == null || finished(initial)) return;
        try {
            BlockchainWorkItem item = transactions.execute(status -> prepare(initial));
            if (item == null || item.transactionHash() == null) return;
            if (item.chainId() != null && (item.chainId() != properties.chainId()
                || !properties.registryAddress().equalsIgnoreCase(item.contractAddress())
                || !properties.relayerFromAddress().equalsIgnoreCase(item.fromAddress()))) {
                recordFailure(item, "Stored transaction configuration differs from the active relayer; review required", true);
                return;
            }
            if (complete(item, client.receipt(item.transactionHash()))) return;
            if (item.rawTransaction() == null) {
                recordFailure(item, "Historical transaction has no signed bytes; waiting for its receipt without re-signing", false);
                return;
            }
            // Commit before a network write, including its potentially ambiguous response.
            transactions.executeWithoutResult(status -> {
                cases.lockLifecycleStatus(item.caseFileId());
                BlockchainWorkItem current = work.find(item.id()).orElseThrow();
                if (!finished(current)) work.submitted(current);
            });
            client.broadcast(item.rawTransaction(), item.transactionHash());
            complete(item, client.receipt(item.transactionHash()));
        } catch (RuntimeException error) {
            BlockchainWorkItem current = work.find(id).orElse(initial);
            recordFailure(current, "Blockchain unavailable or response uncertain; operation retained for retry",
                current.transactionHash() == null && current.attempts() >= 4);
            LOG.warn("Blockchain operation {} retained: {}", id, error.getClass().getSimpleName());
        }
    }

    private BlockchainWorkItem prepare(BlockchainWorkItem initial) {
        cases.lockLifecycleStatus(initial.caseFileId()).orElseThrow(CaseFileQueryService.CaseFileNotFoundException::new);
        BlockchainWorkItem item = work.find(initial.id()).orElseThrow();
        if (finished(item)) return null;
        if (item.transactionHash() != null) return item;
        if (item.operationKey().startsWith("LEGACY:")) {
            work.failed(item, "Historical operation requires manual reconciliation before signing", true);
            return null;
        }
        if (!item.action().equals("CREATE_CASE_FILE") && !cases.findResponseById(item.caseFileId()).orElseThrow()
            .blockchainStatus().equals("CONFIRMED")) return null;
        if (item.action().equals("CLOSE_CASE_FILE") || item.action().equals("CANCEL_CASE_FILE")) {
            if (work.hasFailedNotifications(item.caseFileId())) {
                work.blockFinalization(item);
                return null;
            }
            if (work.hasUnfinishedNotifications(item.caseFileId())) return null;
        }
        work.lockRelayer();
        if (work.hasUnresolvedConfiguration(properties.chainId(), properties.relayerFromAddress(), properties.registryAddress()))
            throw new IllegalStateException("Reconcile previously signed transactions before changing the registry contract");
        BigInteger pending = client.pendingNonce();
        BigInteger reserved = BigInteger.valueOf(work.highestReservedNonce(properties.chainId(), properties.relayerFromAddress()))
            .add(BigInteger.ONE);
        PreparedBlockchainTransaction prepared = client.prepare(item.action(), item.recordId(), item.commitment(), pending.max(reserved));
        work.prepared(item, prepared, properties);
        return work.find(item.id()).orElseThrow();
    }

    private boolean complete(BlockchainWorkItem item, BlockchainReceipt receipt) {
        if (receipt.status() == BlockchainReceipt.Status.PENDING) return false;
        transactions.executeWithoutResult(status -> {
            cases.lockLifecycleStatus(item.caseFileId());
            BlockchainWorkItem current = work.find(item.id()).orElseThrow();
            if (finished(current)) return;
            if (receipt.status() == BlockchainReceipt.Status.CONFIRMED) work.confirmed(current, receipt);
            else work.reverted(current, receipt);
        });
        return true;
    }

    private void recordFailure(BlockchainWorkItem item, String message, boolean terminal) {
        transactions.executeWithoutResult(status -> {
            cases.lockLifecycleStatus(item.caseFileId());
            BlockchainWorkItem current = work.find(item.id()).orElseThrow();
            if (!finished(current)) work.failed(current, message, terminal);
        });
    }
    private static boolean finished(BlockchainWorkItem item) {
        return item.status().equals("CONFIRMED") || item.status().equals("FAILED_FINAL");
    }
    public static class BlockchainSubmissionException extends RuntimeException {
        public BlockchainSubmissionException(String message) { super(message); }
    }
}
