package com.miscobros.casefile.application;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.casefile.api.CaseFileDetailResponse;
import com.miscobros.casefile.domain.CaseFileLifecycleStatus;
import com.miscobros.casefile.persistence.CaseFileRepository;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CaseFileLifecycleService {
    private final CaseFileRepository repository;
    private final CaseFileQueryService caseFileQueryService;
    private final BlockchainSubmissionService blockchainSubmissionService;

    CaseFileLifecycleService(
        CaseFileRepository repository,
        CaseFileQueryService caseFileQueryService,
        BlockchainSubmissionService blockchainSubmissionService
    ) {
        this.repository = repository;
        this.caseFileQueryService = caseFileQueryService;
        this.blockchainSubmissionService = blockchainSubmissionService;
    }

    @Transactional
    public CaseFileDetailResponse pause(UUID caseFileId) {
        return transition(
            caseFileId,
            CaseFileLifecycleStatus.PAUSED,
            "CASE_FILE_PAUSED",
            ignored -> Optional.empty(),
            CaseFileLifecycleStatus.ACTIVE);
    }

    @Transactional
    public CaseFileDetailResponse resume(UUID caseFileId) {
        return transition(
            caseFileId,
            CaseFileLifecycleStatus.ACTIVE,
            "CASE_FILE_RESUMED",
            ignored -> Optional.empty(),
            CaseFileLifecycleStatus.PAUSED);
    }

    @Transactional
    public CaseFileDetailResponse cancel(UUID caseFileId) {
        return transition(
            caseFileId,
            CaseFileLifecycleStatus.CANCELLED,
            "CASE_FILE_CANCELLED",
            blockchainSubmissionService::submitCancelCaseFileIfConfigured,
            CaseFileLifecycleStatus.ACTIVE,
            CaseFileLifecycleStatus.PAUSED);
    }

    @Transactional
    public CaseFileDetailResponse close(UUID caseFileId) {
        return transition(
            caseFileId,
            CaseFileLifecycleStatus.CLOSED,
            "CASE_FILE_CLOSED",
            blockchainSubmissionService::submitCloseCaseFileIfConfigured,
            CaseFileLifecycleStatus.ACTIVE,
            CaseFileLifecycleStatus.PAUSED);
    }

    private CaseFileDetailResponse transition(
        UUID caseFileId,
        CaseFileLifecycleStatus targetStatus,
        String auditAction,
        BlockchainLifecycleSubmitter blockchainLifecycleSubmitter,
        CaseFileLifecycleStatus... allowedCurrentStatuses
    ) {
        CaseFileLifecycleStatus currentStatus = repository.findLifecycleStatusById(caseFileId)
            .orElseThrow(CaseFileQueryService.CaseFileNotFoundException::new);

        if (!isAllowed(currentStatus, allowedCurrentStatuses)) {
            throw new InvalidCaseFileLifecycleTransitionException(currentStatus, targetStatus);
        }

        Optional<String> transactionHash = blockchainLifecycleSubmitter.submit(caseFileId);
        repository.updateLifecycleStatus(caseFileId, targetStatus);
        Map<String, String> details = new HashMap<>();
        details.put("from", currentStatus.name());
        details.put("to", targetStatus.name());
        transactionHash.ifPresent(txHash -> details.put("txHash", txHash));
        repository.insertAudit(
            UUID.randomUUID(),
            caseFileId,
            auditAction,
            details);

        return caseFileQueryService.getCaseFile(caseFileId);
    }

    private boolean isAllowed(CaseFileLifecycleStatus currentStatus, CaseFileLifecycleStatus[] allowedStatuses) {
        for (CaseFileLifecycleStatus allowedStatus : allowedStatuses) {
            if (allowedStatus == currentStatus) {
                return true;
            }
        }
        return false;
    }

    @FunctionalInterface
    private interface BlockchainLifecycleSubmitter {
        Optional<String> submit(UUID caseFileId);
    }

    public static class InvalidCaseFileLifecycleTransitionException extends RuntimeException {
        private final CaseFileLifecycleStatus currentStatus;
        private final CaseFileLifecycleStatus targetStatus;

        InvalidCaseFileLifecycleTransitionException(CaseFileLifecycleStatus currentStatus, CaseFileLifecycleStatus targetStatus) {
            this.currentStatus = currentStatus;
            this.targetStatus = targetStatus;
        }

        public CaseFileLifecycleStatus currentStatus() {
            return currentStatus;
        }

        public CaseFileLifecycleStatus targetStatus() {
            return targetStatus;
        }
    }
}
