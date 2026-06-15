package com.miscobros.debt.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

public record CreateDebtRequest(
    @Valid @NotNull DebtorData debtor,
    @Valid @NotNull CreditorData creditor,
    @Valid @NotNull DebtData debt,
    @AssertTrue boolean disclaimerAccepted
) {
    public record DebtorData(
        @NotBlank @Size(max = 180) String name,
        @NotBlank @Size(max = 32) String taxId,
        @NotBlank @Size(max = 300) String postalAddress,
        @NotBlank @Email @Size(max = 180) String email,
        @NotBlank @Size(max = 40) String phone
    ) {
    }

    public record CreditorData(
        @NotBlank @Email @Size(max = 180) String email,
        @NotBlank @Size(max = 40) String phone,
        @NotBlank @Pattern(regexp = "^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$") String iban
    ) {
    }

    public record DebtData(
        @NotNull @DecimalMin(value = "0.01") BigDecimal amount,
        @NotNull LocalDate originDate,
        @NotBlank @Size(max = 5000) String reason
    ) {
    }
}

