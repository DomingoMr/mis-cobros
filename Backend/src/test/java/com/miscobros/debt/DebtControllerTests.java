package com.miscobros.debt;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@ActiveProfiles("test")
@AutoConfigureMockMvc
@SpringBootTest
class DebtControllerTests {
    @Autowired
    private MockMvc mockMvc;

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
}
