package com.miscobros.casefile.application;

import com.miscobros.commitment.application.CommitmentResult;
import com.miscobros.commitment.application.CaseFileCommitmentService;
import com.miscobros.casefile.api.CreateCaseFileRequest;
import com.miscobros.casefile.persistence.CaseFileRepository;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class CaseFileCreationService {
    private final CaseFileCommitmentService commitmentService;
    private final NotificationScheduleGenerator scheduleGenerator;
    private final CaseFileRepository repository;
    private final CaseFileResponseMapper responseMapper;

    CaseFileCreationService(
        CaseFileCommitmentService commitmentService,
        NotificationScheduleGenerator scheduleGenerator,
        CaseFileRepository repository,
        CaseFileResponseMapper responseMapper
    ) {
        this.commitmentService = commitmentService;
        this.scheduleGenerator = scheduleGenerator;
        this.repository = repository;
        this.responseMapper = responseMapper;
    }

    @Transactional
    public CaseFileCreationResult createCaseFile(CreateCaseFileRequest request, String idempotencyKey) {
        if (!StringUtils.hasText(idempotencyKey)) {
            throw new MissingIdempotencyKeyException();
        }

        CaseFilePayload payload = CaseFileApplicationMapper.toPayload(request);
        String requestHash = commitmentService.requestHash(payload);
        var existing = repository.findIdempotencyRecord(idempotencyKey);
        if (existing.isPresent()) {
            if (!existing.get().requestHash().equals(requestHash)) {
                throw new IdempotencyConflictException();
            }
            return new CaseFileCreationResult(
                repository.findResponseById(existing.get().caseFileId())
                    .map(record -> responseMapper.toResponse(
                        record,
                        repository.findNotificationScheduleByCaseFileId(record.id())))
                    .orElseThrow(),
                false);
        }

        UUID caseFileId = UUID.randomUUID();
        CommitmentResult commitment = commitmentService.createCommitment(caseFileId, payload);
        var notificationSchedule = scheduleGenerator.generate(LocalDate.now(), payload.responseDeadline());

        repository.insertCaseFile(caseFileId, payload, commitment);
        repository.insertVersion(UUID.randomUUID(), caseFileId, commitment);
        repository.insertNotificationSchedule(caseFileId, notificationSchedule);
        repository.insertBlockchainTransaction(UUID.randomUUID(), caseFileId);
        repository.insertOutbox(UUID.randomUUID(), caseFileId, commitment.onchainRecordId(), commitment.commitment());
        repository.insertAudit(UUID.randomUUID(), caseFileId);
        repository.insertIdempotencyRecord(idempotencyKey, requestHash, caseFileId);

        return new CaseFileCreationResult(
            repository.findResponseById(caseFileId)
                .map(record -> responseMapper.toResponse(
                    record,
                    repository.findNotificationScheduleByCaseFileId(record.id())))
                .orElseThrow(),
            true);
    }

    public static class MissingIdempotencyKeyException extends RuntimeException {
    }

    public static class IdempotencyConflictException extends RuntimeException {
    }
}
