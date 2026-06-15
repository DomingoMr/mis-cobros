package com.miscobros.debt.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.debt.domain.DebtLifecycleStatus;
import com.miscobros.debt.persistence.DebtClaimRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class DebtLifecycleServiceTests {
    private final DebtClaimRepository repository = mock(DebtClaimRepository.class);
    private final DebtQueryService debtQueryService = mock(DebtQueryService.class);
    private final BlockchainSubmissionService blockchainSubmissionService = mock(BlockchainSubmissionService.class);
    private final DebtLifecycleService service = new DebtLifecycleService(
        repository,
        debtQueryService,
        blockchainSubmissionService);

    @Test
    void cancelSubmitsBlockchainTransactionBeforeChangingLocalStatus() {
        UUID debtId = UUID.randomUUID();
        when(repository.findLifecycleStatusById(debtId)).thenReturn(Optional.of(DebtLifecycleStatus.ACTIVE));
        when(blockchainSubmissionService.submitCancelDebtIfConfigured(debtId)).thenReturn(Optional.of("0xtx"));

        service.cancel(debtId);

        InOrder order = inOrder(blockchainSubmissionService, repository);
        order.verify(blockchainSubmissionService).submitCancelDebtIfConfigured(debtId);
        order.verify(repository).updateLifecycleStatus(debtId, DebtLifecycleStatus.CANCELLED);
    }

    @Test
    void closeDoesNotChangeLocalStatusWhenBlockchainSubmissionFails() {
        UUID debtId = UUID.randomUUID();
        when(repository.findLifecycleStatusById(debtId)).thenReturn(Optional.of(DebtLifecycleStatus.ACTIVE));
        when(blockchainSubmissionService.submitCloseDebtIfConfigured(debtId))
            .thenThrow(new IllegalStateException("Blockchain unavailable"));

        assertThatThrownBy(() -> service.close(debtId))
            .isInstanceOf(IllegalStateException.class);

        verify(repository, never()).updateLifecycleStatus(debtId, DebtLifecycleStatus.CLOSED);
    }
}
