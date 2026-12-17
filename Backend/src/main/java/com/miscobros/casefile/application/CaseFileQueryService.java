package com.miscobros.casefile.application;

import com.miscobros.casefile.api.CaseFileDetailResponse;
import com.miscobros.casefile.api.CaseFileSummaryResponse;
import com.miscobros.casefile.persistence.CaseFileRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CaseFileQueryService {
    private final CaseFileRepository repository;
    private final CaseFileResponseMapper responseMapper;

    CaseFileQueryService(CaseFileRepository repository, CaseFileResponseMapper responseMapper) {
        this.repository = repository;
        this.responseMapper = responseMapper;
    }

    @Transactional(readOnly = true)
    public List<CaseFileSummaryResponse> listCaseFiles(String organizationId, int limit, int offset) {
        return repository.findSummaries(organizationId, limit, offset).stream()
            .map(record -> responseMapper.toSummaryResponse(
                record,
                repository.findNotificationScheduleByCaseFileId(record.id())))
            .toList();
    }

    @Transactional(readOnly = true)
    public CaseFileDetailResponse getCaseFile(UUID caseFileId) {
        return repository.findDetailById(caseFileId)
            .map(record -> responseMapper.toDetailResponse(
                record,
                repository.findNotificationScheduleByCaseFileId(record.id()),
                repository.findBlockchainTransactionsByCaseFileId(record.id())))
            .orElseThrow(CaseFileNotFoundException::new);
    }

    public static class CaseFileNotFoundException extends RuntimeException {
    }
}
