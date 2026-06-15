package com.miscobros.debt.api;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.debt.application.DebtCreationService;
import com.miscobros.debt.application.DebtCreationService.IdempotencyConflictException;
import com.miscobros.debt.application.DebtCreationService.MissingIdempotencyKeyException;
import com.miscobros.debt.persistence.DebtClaimRepository;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestBody;

@RestController
@RequestMapping("/api/v1/debts")
public class DebtController {
    private final DebtCreationService debtCreationService;
    private final BlockchainSubmissionService blockchainSubmissionService;
    private final DebtClaimRepository repository;

    DebtController(
        DebtCreationService debtCreationService,
        BlockchainSubmissionService blockchainSubmissionService,
        DebtClaimRepository repository
    ) {
        this.debtCreationService = debtCreationService;
        this.blockchainSubmissionService = blockchainSubmissionService;
        this.repository = repository;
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
            .map(record -> new CreateDebtResponse(
                record.id(),
                record.status(),
                record.blockchainStatus(),
                record.onchainDebtId(),
                record.commitment(),
                record.transactionHash(),
                record.amount(),
                record.originDate(),
                record.createdAt()))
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
}

