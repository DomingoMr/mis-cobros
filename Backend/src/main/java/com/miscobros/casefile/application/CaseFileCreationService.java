package com.miscobros.casefile.application;

import com.miscobros.commitment.application.CommitmentResult;
import com.miscobros.security.RequestIdentity;
import com.miscobros.commitment.application.CaseFileCommitmentService;
import com.miscobros.casefile.api.CreateCaseFileRequest;
import com.miscobros.casefile.persistence.CaseFileRepository;
import com.miscobros.casefile.persistence.CaseFileRepository.IdempotencyRecord;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@Service
public class CaseFileCreationService {
    private final CaseFileCommitmentService commitmentService;
    private final NotificationScheduleGenerator scheduleGenerator;
    private final CaseFileRepository repository;
    private final CaseFileResponseMapper responseMapper;
    private final TransactionTemplate transactions;

    CaseFileCreationService(
        CaseFileCommitmentService commitmentService,
        NotificationScheduleGenerator scheduleGenerator,
        CaseFileRepository repository,
        CaseFileResponseMapper responseMapper,
        PlatformTransactionManager transactionManager
    ) {
        this.commitmentService = commitmentService;
        this.scheduleGenerator = scheduleGenerator;
        this.repository = repository;
        this.responseMapper = responseMapper;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public CaseFileCreationResult createCaseFile(CreateCaseFileRequest request, String idempotencyKey, RequestIdentity identity) {
        if (!StringUtils.hasText(idempotencyKey) || idempotencyKey.length() > 120) {
            throw new MissingIdempotencyKeyException();
        }

        CaseFilePayload payload = CaseFileApplicationMapper.toPayload(request);
        SchedulePolicy.validateDeadline(payload.responseDeadline());
        Objects.requireNonNull(identity, "An authenticated organization identity is required");
        try {
            return Objects.requireNonNull(transactions.execute(ignored -> createOrReplay(payload, idempotencyKey, identity)));
        } catch (DuplicateKeyException exception) {
            // A concurrent request may win the unique idempotency key. Read only after our rollback,
            // otherwise PostgreSQL considers the failed transaction aborted and cannot reload it.
            return Objects.requireNonNull(transactions.execute(ignored ->
                repository.findIdempotencyRecord(idempotencyKey, identity.organizationId())
                    .map(existing -> replay(payload, existing))
                    .orElseThrow(() -> exception)));
        }
    }

    private CaseFileCreationResult createOrReplay(CaseFilePayload payload, String idempotencyKey, RequestIdentity identity) {
        var existing = repository.findIdempotencyRecord(idempotencyKey, identity.organizationId());
        if (existing.isPresent()) {
            return replay(payload, existing.get());
        }

        String requestHash = commitmentService.requestHash(payload);
        UUID caseFileId = UUID.randomUUID();
        CommitmentResult commitment = commitmentService.createCommitment(caseFileId, payload);
        var notificationSchedule = scheduleGenerator.generate(LocalDate.now(), payload.responseDeadline());

        repository.insertCaseFile(caseFileId, payload, commitment, identity.organizationId());
        repository.insertVersion(UUID.randomUUID(), caseFileId, commitment);
        repository.insertNotificationSchedule(caseFileId, notificationSchedule);
        repository.insertBlockchainTransaction(UUID.randomUUID(), caseFileId);
        repository.insertOutbox(UUID.randomUUID(), caseFileId, commitment.onchainRecordId(), commitment.commitment());
        repository.insertAudit(UUID.randomUUID(), caseFileId);
        repository.insertIdempotencyRecord(
            idempotencyKey, requestHash, caseFileId, CaseFileCommitmentService.CURRENT_REQUEST_HASH_VERSION, identity.organizationId());

        return new CaseFileCreationResult(
            repository.findResponseById(caseFileId)
                .map(record -> responseMapper.toResponse(
                    record,
                    repository.findNotificationScheduleByCaseFileId(record.id())))
                .orElseThrow(),
            true);
    }

    private CaseFileCreationResult replay(CaseFilePayload payload, IdempotencyRecord existing) {
        String requestHash = commitmentService.requestHash(payload, existing.requestHashVersion());
        if (!existing.requestHash().equals(requestHash)) {
            throw new IdempotencyConflictException();
        }
        if (existing.requestHashVersion() == 1) {
            // Legacy hashes discarded whitespace and allowed field-boundary collisions. Retain the
            // stored hash for compatibility, but compare the exact original payload before replaying.
            var stored = repository.findDetailById(existing.caseFileId()).orElseThrow();
            CaseFilePayload originalPayload = new CaseFilePayload(
                stored.caseNumber(), stored.procedureType(), stored.documentCategory(), stored.subject(),
                stored.description(), stored.responsibleUnit(), stored.responsiblePerson(),
                stored.recipientName(), stored.recipientTaxId(), stored.recipientPostalAddress(),
                stored.recipientEmail(), stored.recipientPhone(), stored.issuingAdministration(),
                stored.issuingUnit(), stored.senderEmail(), stored.senderPhone(), stored.communicationTitle(),
                stored.communicationBody(), stored.templateName(), stored.priority(), stored.responseDeadline(),
                true); // Enforced by the case_files_evidence_notice_required database constraint.
            if (!commitmentService.requestHash(payload).equals(commitmentService.requestHash(originalPayload))) {
                throw new IdempotencyConflictException();
            }
        }
        return new CaseFileCreationResult(
            repository.findResponseById(existing.caseFileId())
                .map(record -> responseMapper.toResponse(
                    record, repository.findNotificationScheduleByCaseFileId(record.id())))
                .orElseThrow(),
            false);
    }

    public static class MissingIdempotencyKeyException extends RuntimeException {
    }

    public static class IdempotencyConflictException extends RuntimeException {
    }
}
