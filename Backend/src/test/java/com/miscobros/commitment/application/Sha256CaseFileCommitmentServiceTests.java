package com.miscobros.commitment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.miscobros.casefile.application.CaseFilePayload;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class Sha256CaseFileCommitmentServiceTests {
    private final Sha256CaseFileCommitmentService service = new Sha256CaseFileCommitmentService("test-key");

    @Test
    void distinguishesDelimiterShiftBetweenFieldsThatCollidedInVersionOne() {
        var left = payload("a|b", "c", "Contenido");
        var right = payload("a", "b|c", "Contenido");

        assertThat(service.requestHash(left, 1)).isEqualTo(service.requestHash(right, 1));
        assertThat(service.requestHash(left)).isNotEqualTo(service.requestHash(right));
        assertThat(service.createCommitment(UUID.randomUUID(), left).payloadDigest())
            .isNotEqualTo(service.createCommitment(UUID.randomUUID(), right).payloadDigest());
    }

    @Test
    void preservesWhitespaceAndLineBreaksInVersionTwo() {
        var formatted = payload(" Asunto ", "Descripcion", "Primera linea\n  segunda linea");
        var flattened = payload("Asunto", "Descripcion", "Primera linea segunda linea");

        assertThat(service.requestHash(formatted, 1)).isEqualTo(service.requestHash(flattened, 1));
        assertThat(service.requestHash(formatted)).isNotEqualTo(service.requestHash(flattened));
    }

    @Test
    void retainsTheLegacyRequestHashFixtureForExistingIdempotencyKeys() {
        var request = payload("Asunto de prueba", "Descripcion", "Primera linea\n  segunda linea");

        assertThat(service.requestHash(request, 1))
            .isEqualTo("0x0fef0abd452fc198c3af16c36e0fbd3644df3fe859406ab1512f87939482fa22");
        assertThat(service.requestHash(request)).isNotEqualTo(service.requestHash(request, 1));
    }

    @Test
    void createsVersionTwoCommitmentsWithStableOpaqueRecordIdAndIndependentSalts() {
        UUID caseFileId = UUID.fromString("9ba4e6d9-08cd-4fee-b39b-43f0a9641a13");
        var request = payload("Asunto", "Descripcion", "Contenido con ñ y 🔒");

        var first = service.createCommitment(caseFileId, request);
        var second = service.createCommitment(caseFileId, request);

        assertThat(first.algorithm()).isEqualTo("SHA-256-SALTED-V2");
        assertThat(first.schemaVersion()).isEqualTo(2);
        assertThat(first.onchainRecordId())
            .isEqualTo("0xd6e6abdd0b55bc65ce79b0621dedce8161639eb2713381b6435b127532ce98d8");
        assertThat(first.onchainRecordId()).isEqualTo(second.onchainRecordId());
        assertThat(first.payloadDigest()).isEqualTo(second.payloadDigest());
        assertThat(first.salt()).hasSize(32).isNotEqualTo(second.salt());
        assertThat(first.commitment()).isNotEqualTo(second.commitment());
        assertThat(service.requestHash(request)).isEqualTo(service.requestHash(request, 2));
    }

    @Test
    void rejectsUnknownHashVersionsInsteadOfSilentlyUsingTheCurrentFormat() {
        assertThatThrownBy(() -> service.requestHash(payload("Asunto", "Descripcion", "Contenido"), 99))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Unsupported request hash version");
    }

    private static CaseFilePayload payload(String subject, String description, String body) {
        return new CaseFilePayload(
            "EXP-TEST-1", "Procedimiento", "Requerimiento", subject, description, "Unidad", "Persona",
            "Destinatario", "TEST-1", "Direccion", "recipient@example.invalid", "+34000000000",
            "Entidad", "Emisor", "sender@example.invalid", "+34000000001", "Titulo", body,
            "Plantilla", "NORMAL", LocalDate.of(2030, 1, 31), true);
    }
}
