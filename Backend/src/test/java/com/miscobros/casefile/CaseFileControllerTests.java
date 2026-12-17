package com.miscobros.casefile;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@ActiveProfiles("test")
@AutoConfigureMockMvc
@SpringBootTest
class CaseFileControllerTests {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NamedParameterJdbcTemplate jdbcTemplate;

    @Test
    void createsCaseFile() throws Exception {
        mockMvc.perform(post("/api/v1/case-files")
                .header("Idempotency-Key", "test-create-case-file-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Subsanacion documental 2026")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").exists())
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.blockchainStatus").value("PENDING_ONCHAIN"))
            .andExpect(jsonPath("$.onchainRecordId").exists())
            .andExpect(jsonPath("$.commitment").exists())
            .andExpect(jsonPath("$.caseNumber").value("EXP-2026-0042"))
            .andExpect(jsonPath("$.notificationSchedule").isArray())
            .andExpect(jsonPath("$.notificationSchedule[0].scheduledDate").exists())
            .andExpect(jsonPath("$.notificationSchedule[0].channels[0]").value("EMAIL"))
            .andExpect(jsonPath("$.notificationSchedule[0].channels[1]").value("SMS"))
            .andExpect(jsonPath("$.notificationSchedule[0].status").value("PENDING"));
    }

    @Test
    void rejectsMissingIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/v1/case-files")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Subsanacion documental 2026")))
            .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsConflictingIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/v1/case-files")
                .header("Idempotency-Key", "test-create-case-file-conflict")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Subsanacion documental 2026")))
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/case-files")
                .header("Idempotency-Key", "test-create-case-file-conflict")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Resolucion consultable")))
            .andExpect(status().isConflict());
    }

    @Test
    void listsAndGetsCaseFileDetails() throws Exception {
        String createdJson = mockMvc.perform(post("/api/v1/case-files")
                .header("Idempotency-Key", "test-query-case-file-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Consulta de expediente 2026")))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String caseFileId = createdJson.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(get("/api/v1/case-files"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").exists())
            .andExpect(jsonPath("$[0].caseNumber").exists())
            .andExpect(jsonPath("$[0].recipientName").exists())
            .andExpect(jsonPath("$[0].completedNotifications").exists())
            .andExpect(jsonPath("$[0].pendingNotifications").exists());

        mockMvc.perform(get("/api/v1/case-files/{caseFileId}", caseFileId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(caseFileId))
            .andExpect(jsonPath("$.recipient.name").value("Empresa Ejemplo S.L."))
            .andExpect(jsonPath("$.sender.administrationName").value("Ayuntamiento de Madrid"))
            .andExpect(jsonPath("$.subject").value("Consulta de expediente 2026"))
            .andExpect(jsonPath("$.blockchainTransactions").isArray())
            .andExpect(jsonPath("$.blockchainTransactions[0].action").value("CREATE_CASE_FILE"))
            .andExpect(jsonPath("$.blockchainTransactions[0].status").value("PENDING"))
            .andExpect(jsonPath("$.notificationSchedule").isArray())
            .andExpect(jsonPath("$.notificationSchedule[0].timelineStatus").exists());
    }

    @Test
    void updatesCaseFileLifecycleStatus() throws Exception {
        String createdJson = mockMvc.perform(post("/api/v1/case-files")
                .header("Idempotency-Key", "test-lifecycle-case-file-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Gestion de estado")))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String caseFileId = createdJson.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(post("/api/v1/case-files/{caseFileId}/pause", caseFileId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PAUSED"));

        mockMvc.perform(post("/api/v1/case-files/{caseFileId}/resume", caseFileId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(post("/api/v1/case-files/{caseFileId}/cancel", caseFileId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(post("/api/v1/case-files/{caseFileId}/resume", caseFileId))
            .andExpect(status().isConflict());
    }

    @Test
    void simulatesNextNotification() throws Exception {
        String createdJson = mockMvc.perform(post("/api/v1/case-files")
                .header("Idempotency-Key", "test-simulate-notification-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Aviso simulado")))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String caseFileId = createdJson.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(post("/api/v1/case-files/{caseFileId}/notifications/simulate", caseFileId).param("sequenceNumber", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completedNotifications").value(1))
            .andExpect(jsonPath("$.notificationSchedule[0].status").value("SENT"))
            .andExpect(jsonPath("$.notificationSchedule[0].timelineStatus").value("COMPLETED"));
    }

    @Test
    void allowsManualNotificationSimulationWhenBlockchainIsDisabled() throws Exception {
        String createdJson = mockMvc.perform(post("/api/v1/case-files")
                .header("Idempotency-Key", "test-simulate-notification-pending-chain")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Aviso bloqueado")))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String caseFileId = createdJson.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(post("/api/v1/case-files/{caseFileId}/notifications/simulate", caseFileId).param("sequenceNumber", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completedNotifications").value(1));
    }

    @Test
    void downloadsCaseFilePdf() throws Exception {
        String createdJson = mockMvc.perform(post("/api/v1/case-files")
                .header("Idempotency-Key", "test-pdf-case-file-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Incluido en PDF")))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String caseFileId = createdJson.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        byte[] pdf = mockMvc.perform(get("/api/v1/case-files/{caseFileId}/pdf", caseFileId))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

        Assertions.assertThat(new String(pdf, 0, 4)).isEqualTo("%PDF");
    }

    private static String validRequest(String subject) {
        return """
            {
              "caseFile": {
                "caseNumber": "EXP-2026-0042",
                "procedureType": "Procedimiento administrativo comun",
                "documentCategory": "Requerimiento",
                "subject": "%s",
                "description": "Expediente de prueba para comunicaciones administrativas.",
                "responsibleUnit": "Servicio de Gestion Tributaria",
                "responsiblePerson": "Maria Garcia"
              },
              "recipient": {
                "name": "Empresa Ejemplo S.L.",
                "taxId": "B12345678",
                "postalAddress": "Calle Ejemplo 12, 1A, 28001 Madrid",
                "email": "destinatario@example.com",
                "phone": "+34 600 000 000"
              },
              "sender": {
                "administrationName": "Ayuntamiento de Madrid",
                "unitName": "Oficina de Atencion Ciudadana",
                "email": "notificaciones@example.com",
                "phone": "+34 900 000 000"
              },
              "communication": {
                "title": "Requerimiento de subsanacion",
                "body": "Se requiere la aportacion de documentacion dentro del plazo indicado.",
                "templateName": "Requerimiento de subsanacion",
                "priority": "NORMAL",
                "responseDeadline": "2026-07-24"
              },
              "evidenceNoticeAccepted": true
            }
            """.formatted(subject);
    }

    private void markCaseFileCreationSent(String caseFileId) {
        var params = new MapSqlParameterSource()
            .addValue("caseFileId", java.util.UUID.fromString(caseFileId));
        jdbcTemplate.update("""
            update case_files set blockchain_status = 'SENT' where id = :caseFileId
            """, params);
        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'SENT',
                chain_id = 31337,
                contract_address = '0x0000000000000000000000000000000000000001',
                from_address = '0x0000000000000000000000000000000000000002',
                tx_hash = '0xcreate'
            where case_file_id = :caseFileId and action = 'CREATE_CASE_FILE'
            """, params);
    }
}
