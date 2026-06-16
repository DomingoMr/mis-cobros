package com.miscobros.debt;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
class DebtControllerTests {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NamedParameterJdbcTemplate jdbcTemplate;

    @Test
    void createsDebtClaim() throws Exception {
        mockMvc.perform(post("/api/v1/debts")
                .header("Idempotency-Key", "test-create-debt-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Factura impagada 2026")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").exists())
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.blockchainStatus").value("PENDING_ONCHAIN"))
            .andExpect(jsonPath("$.onchainDebtId").exists())
            .andExpect(jsonPath("$.commitment").exists())
            .andExpect(jsonPath("$.notificationSchedule").isArray())
            .andExpect(jsonPath("$.notificationSchedule[0].scheduledDate").exists())
            .andExpect(jsonPath("$.notificationSchedule[0].channels[0]").value("EMAIL"))
            .andExpect(jsonPath("$.notificationSchedule[0].channels[1]").value("SMS"))
            .andExpect(jsonPath("$.notificationSchedule[0].status").value("PENDING"));
    }

    @Test
    void rejectsMissingIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/v1/debts")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Factura impagada 2026")))
            .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsConflictingIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/v1/debts")
                .header("Idempotency-Key", "test-create-debt-conflict")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Factura impagada 2026")))
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/debts")
                .header("Idempotency-Key", "test-create-debt-conflict")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Prestamo vencido")))
            .andExpect(status().isConflict());
    }

    @Test
    void listsAndGetsDebtClaimDetails() throws Exception {
        String createdDebtJson = mockMvc.perform(post("/api/v1/debts")
                .header("Idempotency-Key", "test-query-debt-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Factura consultable 2026")))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String debtId = createdDebtJson.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(get("/api/v1/debts"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").exists())
            .andExpect(jsonPath("$[0].debtorName").exists())
            .andExpect(jsonPath("$[0].completedNotifications").exists())
            .andExpect(jsonPath("$[0].pendingNotifications").exists());

        mockMvc.perform(get("/api/v1/debts/{debtId}", debtId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(debtId))
            .andExpect(jsonPath("$.debtor.name").value("Empresa Ejemplo S.L."))
            .andExpect(jsonPath("$.creditor.iban").value("ES9121000418450200051332"))
            .andExpect(jsonPath("$.reason").value("Factura consultable 2026"))
            .andExpect(jsonPath("$.blockchainTransactions").isArray())
            .andExpect(jsonPath("$.blockchainTransactions[0].action").value("CREATE_DEBT"))
            .andExpect(jsonPath("$.blockchainTransactions[0].status").value("PENDING"))
            .andExpect(jsonPath("$.notificationSchedule").isArray())
            .andExpect(jsonPath("$.notificationSchedule[0].timelineStatus").exists());
    }

    @Test
    void updatesDebtLifecycleStatus() throws Exception {
        String createdDebtJson = mockMvc.perform(post("/api/v1/debts")
                .header("Idempotency-Key", "test-lifecycle-debt-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Factura con gestion de estado")))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String debtId = createdDebtJson.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(post("/api/v1/debts/{debtId}/pause", debtId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PAUSED"));

        mockMvc.perform(post("/api/v1/debts/{debtId}/resume", debtId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(post("/api/v1/debts/{debtId}/cancel", debtId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));

        mockMvc.perform(post("/api/v1/debts/{debtId}/resume", debtId))
            .andExpect(status().isConflict());
    }

    @Test
    void simulatesNextDebtorNotification() throws Exception {
        String createdDebtJson = mockMvc.perform(post("/api/v1/debts")
                .header("Idempotency-Key", "test-simulate-notification-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Factura con aviso simulado")))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String debtId = createdDebtJson.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        markDebtCreationSent(debtId);

        mockMvc.perform(post("/api/v1/debts/{debtId}/notifications/simulate", debtId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.completedNotifications").value(1))
            .andExpect(jsonPath("$.notificationSchedule[0].status").value("SENT"))
            .andExpect(jsonPath("$.notificationSchedule[0].timelineStatus").value("COMPLETED"));
    }

    @Test
    void rejectsNotificationSimulationBeforeDebtIsRegisteredOnChain() throws Exception {
        String createdDebtJson = mockMvc.perform(post("/api/v1/debts")
                .header("Idempotency-Key", "test-simulate-notification-pending-chain")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Factura con aviso bloqueado")))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String debtId = createdDebtJson.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(post("/api/v1/debts/{debtId}/notifications/simulate", debtId))
            .andExpect(status().isConflict());
    }

    @Test
    void downloadsDebtClaimPdf() throws Exception {
        String createdDebtJson = mockMvc.perform(post("/api/v1/debts")
                .header("Idempotency-Key", "test-pdf-debt-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validRequest("Factura incluida en PDF")))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String debtId = createdDebtJson.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        byte[] pdf = mockMvc.perform(get("/api/v1/debts/{debtId}/pdf", debtId))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

        Assertions.assertThat(new String(pdf, 0, 4)).isEqualTo("%PDF");
    }

    private static String validRequest(String reason) {
        return """
            {
              "debtor": {
                "name": "Empresa Ejemplo S.L.",
                "taxId": "B12345678",
                "postalAddress": "Calle Ejemplo 12, 1A, 28001 Madrid",
                "email": "deudor@example.com",
                "phone": "+34 600 000 000"
              },
              "creditor": {
                "email": "acreedor@example.com",
                "phone": "+34 900 000 000",
                "iban": "ES9121000418450200051332"
              },
              "debt": {
                "amount": 2500.00,
                "originDate": "2026-05-27",
                "reason": "%s"
              },
              "disclaimerAccepted": true
            }
            """.formatted(reason);
    }

    private void markDebtCreationSent(String debtId) {
        var params = new MapSqlParameterSource()
            .addValue("debtId", java.util.UUID.fromString(debtId));
        jdbcTemplate.update("""
            update debts set blockchain_status = 'SENT' where id = :debtId
            """, params);
        jdbcTemplate.update("""
            update blockchain_transactions
            set status = 'SENT',
                chain_id = 31337,
                contract_address = '0x0000000000000000000000000000000000000001',
                from_address = '0x0000000000000000000000000000000000000002',
                tx_hash = '0xcreate'
            where debt_id = :debtId and action = 'CREATE_DEBT'
            """, params);
    }
}
