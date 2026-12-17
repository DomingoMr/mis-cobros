package com.miscobros.casefile.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.miscobros.casefile.api.BlockchainTransactionResponse;
import com.miscobros.casefile.api.CaseFileDetailResponse;
import com.miscobros.casefile.api.NotificationScheduleItemResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class CaseFilePdfServiceTests {
    private final CaseFileQueryService queryService = mock(CaseFileQueryService.class);
    private final CaseFilePdfService service = new CaseFilePdfService(queryService);

    @Test
    void submittedTransactionIsNotPresentedAsConfirmed() {
        String pdf = report("SUBMITTED", "SENT", "COMPLETED");

        assertThat(pdf).contains("Enviada; confirmacion pendiente", "Aceptado por el proveedor")
            .doesNotContain("Confirmada en blockchain", "Registrada blockchain");
    }

    @Test
    void unknownProviderOutcomeIsNotPresentedAsCompletedOrDelivered() {
        String pdf = report("CONFIRMED", "DELIVERY_UNKNOWN", "UNKNOWN");

        assertThat(pdf).contains("Confirmada en blockchain", "Resultado del envio desconocido")
            .doesNotContain("Estado envio: Aceptado por el proveedor");
    }

    @Test
    void legacySentHasNoVerifiedConfirmation() {
        assertThat(report("SENT", "PENDING", "PENDING"))
            .contains("Enviada; confirmacion sin verificar")
            .doesNotContain("Confirmada en blockchain", "Registrada blockchain");
    }

    private String report(String blockchainStatus, String deliveryStatus, String timelineStatus) {
        UUID caseFileId = UUID.randomUUID();
        CaseFileDetailResponse detail = mock(CaseFileDetailResponse.class);
        when(queryService.getCaseFile(caseFileId)).thenReturn(detail);
        when(detail.id()).thenReturn(caseFileId);
        when(detail.status()).thenReturn("ACTIVE");
        when(detail.blockchainStatus()).thenReturn(blockchainStatus);
        when(detail.createdAt()).thenReturn(Instant.EPOCH);
        when(detail.responseDeadline()).thenReturn(LocalDate.of(2026, 12, 31));
        when(detail.recipient()).thenReturn(new CaseFileDetailResponse.RecipientResponse(
            "Destinatario de prueba", "TEST", "Direccion ficticia", "recipient@example.invalid", "000000000"));
        when(detail.sender()).thenReturn(new CaseFileDetailResponse.SenderResponse(
            "Entidad ficticia", "Pruebas", "sender@example.invalid", "000000000"));
        when(detail.blockchainTransactions()).thenReturn(List.of(new BlockchainTransactionResponse(
            UUID.randomUUID(), "CREATE_CASE_FILE", blockchainStatus, 31337L,
            "0xregistry", "0xsender", "0xtransaction", null, null, 1, null, null, Instant.EPOCH, Instant.EPOCH)));
        when(detail.notificationSchedule()).thenReturn(List.of(new NotificationScheduleItemResponse(
            1, LocalDate.of(2026, 12, 31), List.of("EMAIL"), deliveryStatus, timelineStatus)));

        String pdf = new String(service.generateCaseFilePdf(caseFileId), StandardCharsets.ISO_8859_1);
        return Pattern.compile("\\(([^\\r\\n]*)\\) Tj ET").matcher(pdf).results()
            .map(match -> match.group(1)).collect(Collectors.joining(" "));
    }
}
