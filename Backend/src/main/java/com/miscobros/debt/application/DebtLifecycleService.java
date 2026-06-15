package com.miscobros.debt.application;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.debt.api.DebtDetailResponse;
import com.miscobros.debt.domain.DebtLifecycleStatus;
import com.miscobros.debt.persistence.DebtClaimRepository;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DebtLifecycleService {
    private final DebtClaimRepository repository;
    private final DebtQueryService debtQueryService;
    private final BlockchainSubmissionService blockchainSubmissionService;

    DebtLifecycleService(
        DebtClaimRepository repository,
        DebtQueryService debtQueryService,
        BlockchainSubmissionService blockchainSubmissionService
    ) {
        this.repository = repository;
        this.debtQueryService = debtQueryService;
        this.blockchainSubmissionService = blockchainSubmissionService;
    }

    @Transactional
    public DebtDetailResponse pause(UUID debtId) {
        return transition(
            debtId,
            DebtLifecycleStatus.PAUSED,
            "DEBT_PAUSED",
            ignored -> Optional.empty(),
            DebtLifecycleStatus.ACTIVE);
    }

    @Transactional
    public DebtDetailResponse resume(UUID debtId) {
        return transition(
            debtId,
            DebtLifecycleStatus.ACTIVE,
            "DEBT_RESUMED",
            ignored -> Optional.empty(),
            DebtLifecycleStatus.PAUSED);
    }

    @Transactional
    public DebtDetailResponse cancel(UUID debtId) {
        return transition(
            debtId,
            DebtLifecycleStatus.CANCELLED,
            "DEBT_CANCELLED",
            blockchainSubmissionService::submitCancelDebtIfConfigured,
            DebtLifecycleStatus.ACTIVE,
            DebtLifecycleStatus.PAUSED);
    }

    @Transactional
    public DebtDetailResponse close(UUID debtId) {
        return transition(
            debtId,
            DebtLifecycleStatus.CLOSED,
            "DEBT_CLOSED",
            blockchainSubmissionService::submitCloseDebtIfConfigured,
            DebtLifecycleStatus.ACTIVE,
            DebtLifecycleStatus.PAUSED);
    }

    private DebtDetailResponse transition(
        UUID debtId,
        DebtLifecycleStatus targetStatus,
        String auditAction,
        BlockchainLifecycleSubmitter blockchainLifecycleSubmitter,
        DebtLifecycleStatus... allowedCurrentStatuses
    ) {
        DebtLifecycleStatus currentStatus = repository.findLifecycleStatusById(debtId)
            .orElseThrow(DebtQueryService.DebtNotFoundException::new);

        if (!isAllowed(currentStatus, allowedCurrentStatuses)) {
            throw new InvalidDebtLifecycleTransitionException(currentStatus, targetStatus);
        }

        Optional<String> transactionHash = blockchainLifecycleSubmitter.submit(debtId);
        repository.updateLifecycleStatus(debtId, targetStatus);
        Map<String, String> details = new HashMap<>();
        details.put("from", currentStatus.name());
        details.put("to", targetStatus.name());
        transactionHash.ifPresent(txHash -> details.put("txHash", txHash));
        repository.insertAudit(
            UUID.randomUUID(),
            debtId,
            auditAction,
            details);

        return debtQueryService.getDebt(debtId);
    }

    private boolean isAllowed(DebtLifecycleStatus currentStatus, DebtLifecycleStatus[] allowedStatuses) {
        for (DebtLifecycleStatus allowedStatus : allowedStatuses) {
            if (allowedStatus == currentStatus) {
                return true;
            }
        }
        return false;
    }

    @FunctionalInterface
    private interface BlockchainLifecycleSubmitter {
        Optional<String> submit(UUID debtId);
    }

    public static class InvalidDebtLifecycleTransitionException extends RuntimeException {
        private final DebtLifecycleStatus currentStatus;
        private final DebtLifecycleStatus targetStatus;

        InvalidDebtLifecycleTransitionException(DebtLifecycleStatus currentStatus, DebtLifecycleStatus targetStatus) {
            this.currentStatus = currentStatus;
            this.targetStatus = targetStatus;
        }

        public DebtLifecycleStatus currentStatus() {
            return currentStatus;
        }

        public DebtLifecycleStatus targetStatus() {
            return targetStatus;
        }
    }
}
