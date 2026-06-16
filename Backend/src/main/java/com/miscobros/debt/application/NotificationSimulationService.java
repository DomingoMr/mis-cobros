package com.miscobros.debt.application;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.debt.api.DebtDetailResponse;
import com.miscobros.debt.persistence.DebtClaimRepository;
import com.miscobros.debt.persistence.NotificationDispatchRecord;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationSimulationService {
    private final DebtClaimRepository repository;
    private final BlockchainSubmissionService blockchainSubmissionService;
    private final DebtQueryService debtQueryService;
    private final boolean enabled;
    private final int batchSize;

    NotificationSimulationService(
        DebtClaimRepository repository,
        BlockchainSubmissionService blockchainSubmissionService,
        DebtQueryService debtQueryService,
        @Value("${miscobros.notifications.simulation.enabled:false}") boolean enabled,
        @Value("${miscobros.notifications.simulation.batch-size:50}") int batchSize
    ) {
        this.repository = repository;
        this.blockchainSubmissionService = blockchainSubmissionService;
        this.debtQueryService = debtQueryService;
        this.enabled = enabled;
        this.batchSize = batchSize;
    }

    @Scheduled(
        initialDelayString = "${miscobros.notifications.simulation.initial-delay-ms:15000}",
        fixedDelayString = "${miscobros.notifications.simulation.fixed-delay-ms:60000}"
    )
    @Transactional
    public void runDueNotificationSimulation() {
        if (enabled) {
            processDueNotifications();
        }
    }

    public int processDueNotifications() {
        return processDispatches(repository.findDueNotificationDispatches(LocalDate.now(), batchSize));
    }

    @Transactional
    public DebtDetailResponse simulateNextNotification(UUID debtId) {
        DebtDetailResponse debt = debtQueryService.getDebt(debtId);
        if (!"SENT".equals(debt.blockchainStatus())) {
            throw new NotificationBlockchainPreconditionException();
        }
        processDispatches(repository.findNextNotificationDispatchesByDebtId(debtId));
        return debtQueryService.getDebt(debtId);
    }

    private int processDispatches(List<NotificationDispatchRecord> dispatches) {
        int processed = 0;
        for (List<NotificationDispatchRecord> batch : groupByDebtAndSequence(dispatches).values()) {
            processBatch(batch);
            processed++;
        }
        return processed;
    }

    private void processBatch(List<NotificationDispatchRecord> batch) {
        NotificationDispatchRecord firstDispatch = batch.getFirst();
        List<UUID> scheduleIds = batch.stream().map(NotificationDispatchRecord::scheduleId).toList();
        String channels = String.join(", ", batch.stream().map(NotificationDispatchRecord::channel).sorted().toList());

        try {
            blockchainSubmissionService.submitNotificationIfConfigured(
                firstDispatch.debtId(),
                firstDispatch.scheduleId(),
                firstDispatch.sequenceNumber());
            repository.markNotificationSchedulesSent(scheduleIds);
            repository.insertAudit(
                UUID.randomUUID(),
                firstDispatch.debtId(),
                "DEBTOR_NOTIFICATION_SIMULATED",
                Map.of(
                    "sequenceNumber", Integer.toString(firstDispatch.sequenceNumber()),
                    "scheduledDate", firstDispatch.scheduledDate().toString(),
                    "channels", channels,
                    "debtorEmail", firstDispatch.debtorEmail(),
                    "debtorPhone", firstDispatch.debtorPhone()));
        } catch (RuntimeException exception) {
            repository.markNotificationSchedulesFailed(scheduleIds);
        }
    }

    private static Map<DispatchKey, List<NotificationDispatchRecord>> groupByDebtAndSequence(
        List<NotificationDispatchRecord> dispatches
    ) {
        Map<DispatchKey, List<NotificationDispatchRecord>> grouped = new LinkedHashMap<>();
        for (NotificationDispatchRecord dispatch : dispatches) {
            grouped.computeIfAbsent(
                new DispatchKey(dispatch.debtId(), dispatch.sequenceNumber()),
                ignored -> new ArrayList<>()).add(dispatch);
        }
        return grouped;
    }

    private record DispatchKey(UUID debtId, int sequenceNumber) {
    }

    public static class NotificationBlockchainPreconditionException extends RuntimeException {
    }
}
