package com.miscobros.casefile.application;

import com.miscobros.casefile.api.CreateCaseFileResponse;

public record CaseFileCreationResult(CreateCaseFileResponse response, boolean created) {
}

