package com.miscobros.casefile.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.casefile.domain.CaseFileLifecycleStatus;
import com.miscobros.casefile.persistence.CaseFileRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class CaseFileLifecycleServiceTests {
    private final CaseFileRepository repository = mock(CaseFileRepository.class);
    private final CaseFileQueryService caseFileQueryService = mock(CaseFileQueryService.class);
    private final BlockchainSubmissionService blockchainSubmissionService = mock(BlockchainSubmissionService.class);
    private final CaseFileLifecycleService service = new CaseFileLifecycleService(
        repository,
        caseFileQueryService,
        blockchainSubmissionService);

    @Test
    void cancelSubmitsBlockchainTransactionBeforeChangingLocalStatus() {
        UUID caseFileId = UUID.randomUUID();
        when(repository.findLifecycleStatusById(caseFileId)).thenReturn(Optional.of(CaseFileLifecycleStatus.ACTIVE));
        when(blockchainSubmissionService.submitCancelCaseFileIfConfigured(caseFileId)).thenReturn(Optional.of("0xtx"));

        service.cancel(caseFileId);

        InOrder order = inOrder(blockchainSubmissionService, repository);
        order.verify(blockchainSubmissionService).submitCancelCaseFileIfConfigured(caseFileId);
        order.verify(repository).updateLifecycleStatus(caseFileId, CaseFileLifecycleStatus.CANCELLED);
    }

    @Test
    void closeDoesNotChangeLocalStatusWhenBlockchainSubmissionFails() {
        UUID caseFileId = UUID.randomUUID();
        when(repository.findLifecycleStatusById(caseFileId)).thenReturn(Optional.of(CaseFileLifecycleStatus.ACTIVE));
        when(blockchainSubmissionService.submitCloseCaseFileIfConfigured(caseFileId))
            .thenThrow(new IllegalStateException("Blockchain unavailable"));

        assertThatThrownBy(() -> service.close(caseFileId))
            .isInstanceOf(IllegalStateException.class);

        verify(repository, never()).updateLifecycleStatus(caseFileId, CaseFileLifecycleStatus.CLOSED);
    }
}
