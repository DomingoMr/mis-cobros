package com.miscobros.debt.application;

import com.miscobros.debt.api.CreateDebtResponse;

public record DebtCreationResult(CreateDebtResponse response, boolean created) {
}

