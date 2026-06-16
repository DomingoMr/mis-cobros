package com.miscobros.debt.api;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.blockchain.application.BlockchainSubmissionService.BlockchainSubmissionException;
import com.miscobros.debt.application.DebtCreationService;
import com.miscobros.debt.application.DebtCreationService.IdempotencyConflictException;
import com.miscobros.debt.application.DebtCreationService.MissingIdempotencyKeyException;
import com.miscobros.debt.application.DebtLifecycleService;
import com.miscobros.debt.application.DebtLifecycleService.InvalidDebtLifecycleTransitionException;
import com.miscobros.debt.application.DebtPdfService;
import com.miscobros.debt.application.DebtQueryService;
import com.miscobros.debt.application.DebtQueryService.DebtNotFoundException;
import com.miscobros.debt.application.DebtResponseMapper;
import com.miscobros.debt.application.NotificationSimulationService;
import com.miscobros.debt.application.NotificationSimulationService.NotificationBlockchainPreconditionException;
import com.miscobros.debt.persistence.DebtClaimRepository;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/debts")
public class DebtController {
    private final DebtCreationService debtCreationService;
    private final DebtQueryService debtQueryService;
    private final DebtLifecycleService debtLifecycleService;
    private final DebtPdfService debtPdfService;
    private final NotificationSimulationService notificationSimulationService;
    private final BlockchainSubmissionService blockchainSubmissionService;
    private final DebtClaimRepository repository;

    DebtController(
        DebtCreationService debtCreationService,
        DebtQueryService debtQueryService,
        DebtLifecycleService debtLifecycleService,
        DebtPdfService debtPdfService,
        NotificationSimulationService notificationSimulationService,
        BlockchainSubmissionService blockchainSubmissionService,
        DebtClaimRepository repository
    ) {
        this.debtCreationService = debtCreationService;
        this.debtQueryService = debtQueryService;
        this.debtLifecycleService = debtLifecycleService;
        this.debtPdfService = debtPdfService;
        this.notificationSimulationService = notificationSimulationService;
        this.blockchainSubmissionService = blockchainSubmissionService;
        this.repository = repository;
    }

    @GetMapping
    public List<DebtSummaryResponse> listDebts() {
        return debtQueryService.listDebts();
    }

    @GetMapping("/{debtId}")
    public DebtDetailResponse getDebt(@PathVariable UUID debtId) {
        return debtQueryService.getDebt(debtId);
    }

    @GetMapping(value = "/{debtId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadDebtPdf(@PathVariable UUID debtId) {
        byte[] pdf = debtPdfService.generateDebtClaimPdf(debtId);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"reclamacion-" + debtId + ".pdf\"")
            .contentType(MediaType.APPLICATION_PDF)
            .body(pdf);
    }

    @PostMapping("/{debtId}/pause")
    public DebtDetailResponse pauseDebt(@PathVariable UUID debtId) {
        return debtLifecycleService.pause(debtId);
    }

    @PostMapping("/{debtId}/resume")
    public DebtDetailResponse resumeDebt(@PathVariable UUID debtId) {
        return debtLifecycleService.resume(debtId);
    }

    @PostMapping("/{debtId}/cancel")
    public DebtDetailResponse cancelDebt(@PathVariable UUID debtId) {
        return debtLifecycleService.cancel(debtId);
    }

    @PostMapping("/{debtId}/close")
    public DebtDetailResponse closeDebt(@PathVariable UUID debtId) {
        return debtLifecycleService.close(debtId);
    }

    @PostMapping("/{debtId}/notifications/simulate")
    public DebtDetailResponse simulateNextNotification(@PathVariable UUID debtId) {
        return notificationSimulationService.simulateNextNotification(debtId);
    }

    @PostMapping
    public ResponseEntity<CreateDebtResponse> createDebt(
        @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
        @Valid @RequestBody CreateDebtRequest request
    ) {
        var result = debtCreationService.createDebt(request, idempotencyKey);
        if (result.created()) {
            blockchainSubmissionService.submitCreateDebtIfConfigured(result.response().id());
        }
        CreateDebtResponse response = repository.findResponseById(result.response().id())
            .map(record -> DebtResponseMapper.toResponse(
                record,
                repository.findNotificationScheduleByDebtId(record.id())))
            .orElse(result.response());

        return ResponseEntity
            .created(URI.create("/api/v1/debts/" + response.id()))
            .body(response);
    }

    @ExceptionHandler(MissingIdempotencyKeyException.class)
    ResponseEntity<ProblemDetail> handleMissingIdempotencyKey() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST,
            "Idempotency-Key header is required for debt creation.");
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

    @ExceptionHandler(DebtNotFoundException.class)
    ResponseEntity<ProblemDetail> handleDebtNotFound() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.NOT_FOUND,
            "Debt claim was not found.");
        problem.setTitle("Debt claim not found");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
    }

    @ExceptionHandler(InvalidDebtLifecycleTransitionException.class)
    ResponseEntity<ProblemDetail> handleInvalidDebtLifecycleTransition(InvalidDebtLifecycleTransitionException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT,
            "Cannot transition debt claim from "
                + exception.currentStatus()
                + " to "
                + exception.targetStatus()
                + ".");
        problem.setTitle("Invalid debt lifecycle transition");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(BlockchainSubmissionException.class)
    ResponseEntity<ProblemDetail> handleBlockchainSubmissionException() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_GATEWAY,
            "Could not submit lifecycle transaction to the debt registry smart contract.");
        problem.setTitle("Blockchain transaction failed");
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(problem);
    }

    @ExceptionHandler(NotificationBlockchainPreconditionException.class)
    ResponseEntity<ProblemDetail> handleNotificationBlockchainPreconditionException() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT,
            "Cannot register debtor notifications until the debt claim creation transaction is confirmed on-chain.");
        problem.setTitle("Debt claim is not registered on-chain");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }
}
