package com.miscobros.debt.application;

import com.miscobros.commitment.application.CommitmentResult;
import com.miscobros.commitment.application.DebtCommitmentService;
import com.miscobros.debt.api.CreateDebtRequest;
import com.miscobros.debt.persistence.DebtClaimRepository;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class DebtCreationService {
    private final DebtCommitmentService commitmentService;
    private final NotificationScheduleGenerator scheduleGenerator;
    private final DebtClaimRepository repository;

    DebtCreationService(
        DebtCommitmentService commitmentService,
        NotificationScheduleGenerator scheduleGenerator,
        DebtClaimRepository repository
    ) {
        this.commitmentService = commitmentService;
        this.scheduleGenerator = scheduleGenerator;
        this.repository = repository;
    }

    @Transactional
    public DebtCreationResult createDebt(CreateDebtRequest request, String idempotencyKey) {
        if (!StringUtils.hasText(idempotencyKey)) {
            throw new MissingIdempotencyKeyException();
        }

        DebtPayload payload = DebtApplicationMapper.toPayload(request);
        String requestHash = commitmentService.requestHash(payload);
        var existing = repository.findIdempotencyRecord(idempotencyKey);
        if (existing.isPresent()) {
            if (!existing.get().requestHash().equals(requestHash)) {
                throw new IdempotencyConflictException();
            }
            return new DebtCreationResult(
                repository.findResponseById(existing.get().debtId())
                    .map(record -> DebtResponseMapper.toResponse(
                        record,
                        repository.findNotificationScheduleByDebtId(record.id())))
                    .orElseThrow(),
                false);
        }

        UUID debtId = UUID.randomUUID();
        CommitmentResult commitment = commitmentService.createCommitment(debtId, payload);
        var notificationSchedule = scheduleGenerator.generate(LocalDate.now());

        repository.insertDebt(debtId, payload, commitment);
        repository.insertVersion(UUID.randomUUID(), debtId, commitment);
        repository.insertNotificationSchedule(debtId, notificationSchedule);
        repository.insertBlockchainTransaction(UUID.randomUUID(), debtId);
        repository.insertOutbox(UUID.randomUUID(), debtId, commitment.onchainDebtId(), commitment.commitment());
        repository.insertAudit(UUID.randomUUID(), debtId);
        repository.insertIdempotencyRecord(idempotencyKey, requestHash, debtId);

        return new DebtCreationResult(
            repository.findResponseById(debtId)
                .map(record -> DebtResponseMapper.toResponse(
                    record,
                    repository.findNotificationScheduleByDebtId(record.id())))
                .orElseThrow(),
            true);
    }

    public static class MissingIdempotencyKeyException extends RuntimeException {
    }

    public static class IdempotencyConflictException extends RuntimeException {
    }
}
