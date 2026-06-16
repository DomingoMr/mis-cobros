package com.miscobros.debt.application;

import com.miscobros.debt.api.DebtDetailResponse;
import com.miscobros.debt.api.DebtSummaryResponse;
import com.miscobros.debt.persistence.DebtClaimRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DebtQueryService {
    private final DebtClaimRepository repository;

    DebtQueryService(DebtClaimRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<DebtSummaryResponse> listDebts() {
        return repository.findAllSummaries().stream()
            .map(record -> DebtResponseMapper.toSummaryResponse(
                record,
                repository.findNotificationScheduleByDebtId(record.id())))
            .toList();
    }

    @Transactional(readOnly = true)
    public DebtDetailResponse getDebt(UUID debtId) {
        return repository.findDetailById(debtId)
            .map(record -> DebtResponseMapper.toDetailResponse(
                record,
                repository.findNotificationScheduleByDebtId(record.id()),
                repository.findBlockchainTransactionsByDebtId(record.id())))
            .orElseThrow(DebtNotFoundException::new);
    }

    public static class DebtNotFoundException extends RuntimeException {
    }
}
