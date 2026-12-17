package com.miscobros.casefile.application;

import com.miscobros.security.RequestIdentity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.miscobros.casefile.api.CreateCaseFileRequest;
import com.miscobros.casefile.persistence.CaseFileRepository;
import com.miscobros.commitment.application.CaseFileCommitmentService;
import com.miscobros.commitment.application.CommitmentResult;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

@ActiveProfiles("test")
@SpringBootTest
class CaseFileCreationServiceTests {
    private static final RequestIdentity TEST_IDENTITY = new RequestIdentity("test-organization", "test-actor", false);
    @Autowired private CaseFileCreationService service;
    @Autowired private CaseFileCommitmentService commitmentService;
    @Autowired private CaseFileRepository repository;
    @Autowired private NotificationScheduleGenerator scheduleGenerator;
    @Autowired private CaseFileResponseMapper responseMapper;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private NamedParameterJdbcTemplate jdbc;

    @Test
    void concurrentIdenticalRequestsCommitOneCaseFileAndReturnTheSameResult() throws Exception {
        String key = UUID.randomUUID().toString();
        String caseNumber = "CONCURRENT-" + UUID.randomUUID();
        var request = request(caseNumber, "Misma solicitud", "Descripcion");
        var concurrentService = serviceWithConcurrentCommitmentBarrier();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> concurrentService.createCaseFile(request, key, TEST_IDENTITY));
            var second = pool.submit(() -> concurrentService.createCaseFile(request, key, TEST_IDENTITY));
            var left = first.get(20, TimeUnit.SECONDS);
            var right = second.get(20, TimeUnit.SECONDS);

            assertThat(left.response().id()).isEqualTo(right.response().id());
            assertThat(left.response().commitment()).isEqualTo(right.response().commitment());
            assertThat(List.of(left.created(), right.created())).containsExactlyInAnyOrder(true, false);
            assertThat(countCaseFiles(caseNumber)).isEqualTo(1);
            assertThat(repository.findIdempotencyRecord(key, TEST_IDENTITY.organizationId()).orElseThrow().caseFileId())
                .isEqualTo(left.response().id());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentDifferentRequestsReturnAConflictWithoutCommittingAnExtraCaseFile() throws Exception {
        String key = UUID.randomUUID().toString();
        String caseNumber = "CONFLICT-" + UUID.randomUUID();
        var concurrentService = serviceWithConcurrentCommitmentBarrier();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> concurrentService.createCaseFile(
                request(caseNumber, "Solicitud A", "Descripcion"), key, TEST_IDENTITY));
            var second = pool.submit(() -> concurrentService.createCaseFile(
                request(caseNumber, "Solicitud B", "Descripcion"), key, TEST_IDENTITY));
            int created = 0;
            int conflicts = 0;
            for (var result : List.of(first, second)) {
                try {
                    assertThat(result.get(20, TimeUnit.SECONDS).created()).isTrue();
                    created++;
                } catch (ExecutionException exception) {
                    assertThat(exception.getCause())
                        .isInstanceOf(CaseFileCreationService.IdempotencyConflictException.class);
                    conflicts++;
                }
            }
            assertThat(created).isEqualTo(1);
            assertThat(conflicts).isEqualTo(1);
            assertThat(countCaseFiles(caseNumber)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsDelimiterCollisionsForNewIdempotencyKeys() {
        String key = UUID.randomUUID().toString();
        String caseNumber = "DELIMITER-" + UUID.randomUUID();
        var first = service.createCaseFile(request(caseNumber, "a|b", "c"), key, TEST_IDENTITY);

        assertThat(repository.findIdempotencyRecord(key, TEST_IDENTITY.organizationId()).orElseThrow().requestHashVersion()).isEqualTo(2);
        assertThatThrownBy(() -> service.createCaseFile(request(caseNumber, "a", "b|c"), key, TEST_IDENTITY))
            .isInstanceOf(CaseFileCreationService.IdempotencyConflictException.class);
        assertThat(countCaseFiles(caseNumber)).isEqualTo(1);
        assertThat(repository.findResponseById(first.response().id()).orElseThrow().commitment())
            .isEqualTo(first.response().commitment());
    }

    @Test
    void replaysLegacyIdempotencyHashesWithoutChangingTheExistingCaseFile() {
        String key = UUID.randomUUID().toString();
        String caseNumber = "LEGACY-" + UUID.randomUUID();
        var originalRequest = request(caseNumber, "Asunto  original", "Descripcion");
        var original = service.createCaseFile(originalRequest, key, TEST_IDENTITY);
        String legacyHash = markLegacyIdempotencyRecord(key, originalRequest);

        var replay = service.createCaseFile(originalRequest, key, TEST_IDENTITY);

        assertThat(replay.created()).isFalse();
        assertThat(replay.response().id()).isEqualTo(original.response().id());
        assertThat(replay.response().commitment()).isEqualTo(original.response().commitment());
        assertThat(replay.response().subject()).isEqualTo("Asunto  original");
        assertThat(repository.findIdempotencyRecord(key, TEST_IDENTITY.organizationId()).orElseThrow().requestHashVersion()).isEqualTo(1);
        assertThat(repository.findIdempotencyRecord(key, TEST_IDENTITY.organizationId()).orElseThrow().requestHash()).isEqualTo(legacyHash);
    }

    @Test
    void rejectsLegacyDelimiterCollisionWithoutRewritingHistoricalData() {
        String key = UUID.randomUUID().toString();
        String caseNumber = "LEGACY-DELIMITER-" + UUID.randomUUID();
        var originalRequest = request(caseNumber, "a|b", "c");
        var collidingRequest = request(caseNumber, "a", "b|c");
        var original = service.createCaseFile(originalRequest, key, TEST_IDENTITY);
        String legacyHash = markLegacyIdempotencyRecord(key, originalRequest);
        assertThat(commitmentService.requestHash(CaseFileApplicationMapper.toPayload(collidingRequest), 1))
            .isEqualTo(legacyHash);

        assertThatThrownBy(() -> service.createCaseFile(collidingRequest, key, TEST_IDENTITY))
            .isInstanceOf(CaseFileCreationService.IdempotencyConflictException.class);

        assertHistoricalCaseAndKeyUnchanged(key, caseNumber, legacyHash, original, "a|b");
    }

    @Test
    void rejectsLegacyWhitespaceCollisionWithoutRewritingHistoricalData() {
        String key = UUID.randomUUID().toString();
        String caseNumber = "LEGACY-SPACE-" + UUID.randomUUID();
        var originalRequest = request(caseNumber, "Asunto  original", "Descripcion\n  detallada");
        var normalizedRequest = request(caseNumber, "Asunto original", "Descripcion detallada");
        var original = service.createCaseFile(originalRequest, key, TEST_IDENTITY);
        String legacyHash = markLegacyIdempotencyRecord(key, originalRequest);
        assertThat(commitmentService.requestHash(CaseFileApplicationMapper.toPayload(normalizedRequest), 1))
            .isEqualTo(legacyHash);

        assertThatThrownBy(() -> service.createCaseFile(normalizedRequest, key, TEST_IDENTITY))
            .isInstanceOf(CaseFileCreationService.IdempotencyConflictException.class);

        assertHistoricalCaseAndKeyUnchanged(key, caseNumber, legacyHash, original, "Asunto  original");
        assertThat(repository.findDetailById(original.response().id()).orElseThrow().description())
            .isEqualTo("Descripcion\n  detallada");
    }

    @Test
    void rejectsMissingAndOverlongKeysBeforeCreatingData() {
        var request = request("INVALID-KEY", "Asunto", "Descripcion");
        for (String key : new String[] {null, "", "  ", "x".repeat(121)}) {
            assertThatThrownBy(() -> service.createCaseFile(request, key, TEST_IDENTITY))
                .isInstanceOf(CaseFileCreationService.MissingIdempotencyKeyException.class);
        }
        assertThat(countCaseFiles("INVALID-KEY")).isZero();
    }

    /** Force both transactions past the initial lookup to exercise the unique-key race. */
    private CaseFileCreationService serviceWithConcurrentCommitmentBarrier() {
        var barrier = new CyclicBarrier(2);
        var synchronizedCommitments = new CaseFileCommitmentService() {
            @Override
            public CommitmentResult createCommitment(UUID caseFileId, CaseFilePayload payload) {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                } catch (Exception exception) {
                    throw new IllegalStateException("Concurrent creation barrier failed", exception);
                }
                return commitmentService.createCommitment(caseFileId, payload);
            }

            @Override
            public String requestHash(CaseFilePayload payload, int version) {
                return commitmentService.requestHash(payload, version);
            }
        };
        return new CaseFileCreationService(
            synchronizedCommitments, scheduleGenerator, repository, responseMapper, transactionManager);
    }

    private long countCaseFiles(String caseNumber) {
        return jdbc.queryForObject("select count(*) from case_files where case_number = :caseNumber",
            Map.of("caseNumber", caseNumber), Long.class);
    }

    private String markLegacyIdempotencyRecord(String key, CreateCaseFileRequest originalRequest) {
        String legacyHash = commitmentService.requestHash(CaseFileApplicationMapper.toPayload(originalRequest), 1);
        jdbc.update("""
            update idempotency_records set request_hash = :hash, request_hash_version = 1
            where idempotency_key = :key
            """, Map.of("key", key, "hash", legacyHash));
        return legacyHash;
    }

    private void assertHistoricalCaseAndKeyUnchanged(
        String key, String caseNumber, String legacyHash, CaseFileCreationResult original, String subject
    ) {
        var stored = repository.findDetailById(original.response().id()).orElseThrow();
        var idempotency = repository.findIdempotencyRecord(key, TEST_IDENTITY.organizationId()).orElseThrow();
        assertThat(stored.subject()).isEqualTo(subject);
        assertThat(stored.commitment()).isEqualTo(original.response().commitment());
        assertThat(idempotency.requestHash()).isEqualTo(legacyHash);
        assertThat(idempotency.requestHashVersion()).isEqualTo(1);
        assertThat(countCaseFiles(caseNumber)).isEqualTo(1);
    }

    private static CreateCaseFileRequest request(String caseNumber, String subject, String description) {
        return new CreateCaseFileRequest(
            new CreateCaseFileRequest.CaseFileData(caseNumber, "Validacion local", "Prueba", subject,
                description, "Equipo de pruebas", "Persona de prueba"),
            new CreateCaseFileRequest.RecipientData("Destinatario de prueba", "TEST-LOCAL", "Direccion ficticia",
                "recipient@example.invalid", "+34000000000"),
            new CreateCaseFileRequest.SenderData("Entidad ficticia", "Pruebas", "sender@example.invalid",
                "+34000000001"),
            new CreateCaseFileRequest.CommunicationData("Notificacion de prueba", "Contenido sintetico",
                "Prueba local", "NORMAL", LocalDate.now().plusDays(14)),
            true);
    }
}
