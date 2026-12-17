package com.miscobros.casefile.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.casefile.api.CaseFileDetailResponse;
import com.miscobros.casefile.domain.CaseFileLifecycleStatus;
import com.miscobros.casefile.persistence.CaseFileRepository;
import com.miscobros.notification.persistence.NotificationWorkRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class CaseFileLifecycleServiceTests {
    private final CaseFileRepository repository = mock(CaseFileRepository.class);
    private final CaseFileQueryService queries = mock(CaseFileQueryService.class);
    private final BlockchainSubmissionService blockchain = mock(BlockchainSubmissionService.class);
    private final NotificationSimulationService notifications = mock(NotificationSimulationService.class);
    private final NotificationWorkRepository delivery = mock(NotificationWorkRepository.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final CaseFileLifecycleService service = new CaseFileLifecycleService(
            repository, queries, blockchain, notifications, delivery, manager);
    private final UUID caseId = UUID.randomUUID();

    @BeforeEach
    void configureTransactionAndConfirmedCreation() {
        when(manager.getTransaction(any())).thenAnswer(ignored -> new SimpleTransactionStatus());
        when(blockchain.enabled()).thenReturn(true);
        when(repository.lockLifecycleStatus(caseId)).thenReturn(Optional.of(CaseFileLifecycleStatus.ACTIVE));
        CaseFileDetailResponse detail = mock(CaseFileDetailResponse.class);
        when(detail.blockchainStatus()).thenReturn("CONFIRMED");
        when(queries.getCaseFile(caseId)).thenReturn(detail);
    }

    @Test
    void closeCommitsItsDurableIntentBeforeProcessingBlockchain() {
        service.close(caseId);

        var order = inOrder(notifications, blockchain, repository, manager);
        order.verify(notifications).enqueueCompletedEvidence(caseId);
        order.verify(blockchain).enqueue(caseId, "CLOSE_CASE_FILE", null, null);
        order.verify(repository).updateLifecycleStatus(caseId, CaseFileLifecycleStatus.CLOSING);
        order.verify(manager).commit(any());
        order.verify(blockchain).processCaseFile(caseId);
        verify(repository, never()).updateLifecycleStatus(caseId, CaseFileLifecycleStatus.CLOSED);
    }

    @Test
    void rpcFailureAfterCommitDoesNotRollbackTheCloseIntent() {
        doThrow(new IllegalStateException("Synthetic RPC outage")).when(blockchain).processCaseFile(caseId);

        assertThatThrownBy(() -> service.close(caseId)).isInstanceOf(IllegalStateException.class);

        var order = inOrder(repository, manager, blockchain);
        order.verify(repository).updateLifecycleStatus(caseId, CaseFileLifecycleStatus.CLOSING);
        order.verify(manager).commit(any());
        order.verify(blockchain).processCaseFile(caseId);
        verify(manager, never()).rollback(any());
    }

    @Test
    void closeRequiresAConfirmedCreation() {
        when(queries.getCaseFile(caseId).blockchainStatus()).thenReturn("SUBMITTED");

        assertThatThrownBy(() -> service.close(caseId))
                .isInstanceOf(NotificationSimulationService.NotificationBlockchainPreconditionException.class);

        verify(repository, never()).updateLifecycleStatus(eq(caseId), any());
        verify(blockchain, never()).enqueue(any(), any(), any(), any());
        verify(blockchain, never()).processCaseFile(any());
    }

    @Test
    void uncertainProviderAcceptanceBlocksClosing() {
        when(delivery.hasUncertainOrSending(caseId)).thenReturn(true);

        assertThatThrownBy(() -> service.cancel(caseId))
                .isInstanceOf(NotificationSimulationService.CaseFileBusyException.class);

        verify(repository, never()).updateLifecycleStatus(eq(caseId), any());
        verify(blockchain, never()).enqueue(any(), any(), any(), any());
    }

    @Test
    void repeatingAPendingCloseDoesNotQueueAnotherOperation() {
        when(repository.lockLifecycleStatus(caseId)).thenReturn(Optional.of(CaseFileLifecycleStatus.CLOSING));

        service.close(caseId);

        verify(blockchain, never()).enqueue(any(), any(), any(), any());
        verify(blockchain).processCaseFile(caseId);
    }
}
