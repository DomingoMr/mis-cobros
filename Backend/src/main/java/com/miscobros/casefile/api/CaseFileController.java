package com.miscobros.casefile.api;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.blockchain.application.BlockchainSubmissionService.BlockchainSubmissionException;
import com.miscobros.casefile.application.CaseFileCreationService;
import com.miscobros.casefile.application.CaseFileAccess;
import com.miscobros.security.CurrentIdentity;
import org.springframework.beans.factory.annotation.Value;
import com.miscobros.casefile.application.CaseFileCreationService.IdempotencyConflictException;
import com.miscobros.casefile.application.CaseFileCreationService.MissingIdempotencyKeyException;
import com.miscobros.casefile.application.CaseFileLifecycleService;
import com.miscobros.casefile.application.CaseFileLifecycleService.InvalidCaseFileLifecycleTransitionException;
import com.miscobros.casefile.application.CaseFilePdfService;
import com.miscobros.casefile.application.CaseFileQueryService;
import com.miscobros.casefile.application.CaseFileQueryService.CaseFileNotFoundException;
import com.miscobros.casefile.application.CaseFileResponseMapper;
import com.miscobros.casefile.application.NotificationSimulationService;
import com.miscobros.casefile.application.NotificationSimulationService.NotificationBlockchainPreconditionException;
import com.miscobros.casefile.persistence.CaseFileRepository;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/case-files")
public class CaseFileController {
    private final CaseFileCreationService caseFileCreationService;
    private final CaseFileQueryService caseFileQueryService;
    private final CaseFileLifecycleService caseFileLifecycleService;
    private final CaseFilePdfService caseFilePdfService;
    private final NotificationSimulationService notificationSimulationService;
    private final BlockchainSubmissionService blockchainSubmissionService;
    private final CaseFileRepository repository;
    private final CaseFileResponseMapper responseMapper;
    private final CaseFileAccess access;
    private final CurrentIdentity identity;
    private final boolean manualEnabled;

    CaseFileController(
        CaseFileCreationService caseFileCreationService,
        CaseFileQueryService caseFileQueryService,
        CaseFileLifecycleService caseFileLifecycleService,
        CaseFilePdfService caseFilePdfService,
        NotificationSimulationService notificationSimulationService,
        BlockchainSubmissionService blockchainSubmissionService,
        CaseFileRepository repository,
        CaseFileResponseMapper responseMapper,
        CaseFileAccess access, CurrentIdentity identity,
        @Value("${miscobros.notifications.manual-enabled:false}") boolean manualEnabled
    ) {
        this.caseFileCreationService = caseFileCreationService;
        this.caseFileQueryService = caseFileQueryService;
        this.caseFileLifecycleService = caseFileLifecycleService;
        this.caseFilePdfService = caseFilePdfService;
        this.notificationSimulationService = notificationSimulationService;
        this.blockchainSubmissionService = blockchainSubmissionService;
        this.repository = repository;
        this.responseMapper = responseMapper;
        this.access = access;
        this.identity = identity;
        this.manualEnabled = manualEnabled;
    }

    @GetMapping
    public List<CaseFileSummaryResponse> listCaseFiles(
        @RequestParam(defaultValue = "100") int limit, @RequestParam(defaultValue = "0") int offset) {
        if (limit < 1 || limit > 200 || offset < 0 || offset > 10000)
            throw new IllegalArgumentException("limit must be 1..200 and offset 0..10000");
        return caseFileQueryService.listCaseFiles(identity.current().organizationId(), limit, offset);
    }

    @GetMapping("/{caseFileId}")
    public CaseFileDetailResponse getCaseFile(@PathVariable UUID caseFileId) {
        access.requireOwned(caseFileId);
        return caseFileQueryService.getCaseFile(caseFileId);
    }

    @GetMapping(value = "/{caseFileId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadCaseFilePdf(@PathVariable UUID caseFileId) {
        access.requireOwned(caseFileId);
        byte[] pdf = caseFilePdfService.generateCaseFilePdf(caseFileId);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"expediente-" + caseFileId + ".pdf\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    @PostMapping("/{caseFileId}/pause")
    public CaseFileDetailResponse pauseCaseFile(@PathVariable UUID caseFileId) {
        access.requireOwned(caseFileId);
        return caseFileLifecycleService.pause(caseFileId);
    }

    @PostMapping("/{caseFileId}/resume")
    public CaseFileDetailResponse resumeCaseFile(@PathVariable UUID caseFileId) {
        access.requireOwned(caseFileId);
        return caseFileLifecycleService.resume(caseFileId);
    }

    @PostMapping("/{caseFileId}/cancel")
    public CaseFileDetailResponse cancelCaseFile(@PathVariable UUID caseFileId) {
        access.requireOwned(caseFileId);
        return caseFileLifecycleService.cancel(caseFileId);
    }

    @PostMapping("/{caseFileId}/close")
    public CaseFileDetailResponse closeCaseFile(@PathVariable UUID caseFileId) {
        access.requireOwned(caseFileId);
        return caseFileLifecycleService.close(caseFileId);
    }

    @PostMapping("/{caseFileId}/notifications/simulate")
    public CaseFileDetailResponse simulateNextNotification(@PathVariable UUID caseFileId, @RequestParam int sequenceNumber) {
        access.requireOwned(caseFileId);
        if (!manualEnabled) throw new org.springframework.security.access.AccessDeniedException("Manual notifications are disabled");
        return notificationSimulationService.simulateNotification(caseFileId, sequenceNumber);
    }

    @PostMapping
    public ResponseEntity<CreateCaseFileResponse> createCaseFile(
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody CreateCaseFileRequest request
    ) {
        var result = caseFileCreationService.createCaseFile(request, idempotencyKey, identity.current());
        if (result.created()) {
            blockchainSubmissionService.submitCreateCaseFileIfConfigured(result.response().id());
        }
        CreateCaseFileResponse response = repository.findResponseById(result.response().id())
            .map(record -> responseMapper.toResponse(
                record,
                repository.findNotificationScheduleByCaseFileId(record.id())))
            .orElse(result.response());

        return ResponseEntity
            .created(URI.create("/api/v1/case-files/" + response.id()))
            .body(response);
    }

    @ExceptionHandler(MissingIdempotencyKeyException.class)
    ResponseEntity<ProblemDetail> handleMissingIdempotencyKey() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST,
            "Idempotency-Key header is required for case file creation.");
        problem.setTitle("Missing idempotency key");
        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ResponseEntity<ProblemDetail> handleIdempotencyConflict() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT,
            "The Idempotency-Key has already been used with a different request.");
        problem.setTitle("Idempotency conflict");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(CaseFileNotFoundException.class)
    ResponseEntity<ProblemDetail> handleCaseFileNotFound() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.NOT_FOUND,
            "Case file was not found.");
        problem.setTitle("Case file not found");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
    }

    @ExceptionHandler(InvalidCaseFileLifecycleTransitionException.class)
    ResponseEntity<ProblemDetail> handleInvalidCaseFileLifecycleTransition(InvalidCaseFileLifecycleTransitionException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT,
            "Cannot transition case file from "
                + exception.currentStatus()
                + " to "
                + exception.targetStatus()
                + ".");
        problem.setTitle("Invalid case file lifecycle transition");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(NotificationSimulationService.CaseFileBusyException.class)
    ResponseEntity<ProblemDetail> handleBusy(NotificationSimulationService.CaseFileBusyException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ProblemDetail> handleInvalidArgument(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage()));
    }

    @ExceptionHandler({org.springframework.web.bind.MethodArgumentNotValidException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> handleInvalidRequest() {
        // Do not hand rejected DTO values to the default resolver, which may log personal data.
        return ResponseEntity.badRequest().body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
            "Invalid request. Check field values and sizes."));
    }

    @ExceptionHandler(BlockchainSubmissionException.class)
    ResponseEntity<ProblemDetail> handleBlockchainSubmissionException() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_GATEWAY,
            "Could not submit lifecycle transaction to the notification evidence smart contract.");
        problem.setTitle("Blockchain transaction failed");
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(problem);
    }

    @ExceptionHandler(NotificationBlockchainPreconditionException.class)
    ResponseEntity<ProblemDetail> handleNotificationBlockchainPreconditionException() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT,
            "Cannot register notifications until the case file creation transaction is confirmed on-chain.");
        problem.setTitle("Case file is not registered on-chain");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }
}
