package com.miscobros.debt.application;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.debt.api.DebtDetailResponse;
import com.miscobros.debt.persistence.DebtClaimRepository;
import com.miscobros.debt.persistence.NotificationDispatchRecord;
import com.miscobros.notification.application.NotificationChannel;
import com.miscobros.notification.application.NotificationMessage;
import com.miscobros.notification.application.NotificationSendResult;
import com.miscobros.notification.application.NotificationSender;
import com.miscobros.notification.config.NotificationDeliveryProperties;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationSimulationService {
    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationSimulationService.class);

    private final DebtClaimRepository repository;
    private final BlockchainSubmissionService blockchainSubmissionService;
    private final NotificationSender notificationSender;
    private final NotificationDeliveryProperties notificationProperties;
    private final DebtQueryService debtQueryService;
    private final boolean enabled;
    private final int batchSize;

    NotificationSimulationService(
        DebtClaimRepository repository,
        BlockchainSubmissionService blockchainSubmissionService,
        NotificationSender notificationSender,
        NotificationDeliveryProperties notificationProperties,
        DebtQueryService debtQueryService,
        @Value("${miscobros.notifications.simulation.enabled:false}") boolean enabled,
        @Value("${miscobros.notifications.simulation.batch-size:50}") int batchSize
    ) {
        this.repository = repository;
        this.blockchainSubmissionService = blockchainSubmissionService;
        this.notificationSender = notificationSender;
        this.notificationProperties = notificationProperties;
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
        int processed = processDispatches(repository.findDueNotificationDispatches(LocalDate.now(), batchSize), false);
        if (processed > 0) {
            LOGGER.info("Processed {} due debtor notification batch(es)", processed);
        }
        return processed;
    }

    @Transactional
    public DebtDetailResponse simulateNextNotification(UUID debtId) {
        DebtDetailResponse debt = debtQueryService.getDebt(debtId);
        if (!"SENT".equals(debt.blockchainStatus())) {
            throw new NotificationBlockchainPreconditionException();
        }
        int processed = processDispatches(repository.findNextNotificationDispatchesByDebtId(debtId), true);
        LOGGER.info("Manual debtor notification request finished for debtId={} processedBatches={}", debtId, processed);
        return debtQueryService.getDebt(debtId);
    }

    private int processDispatches(List<NotificationDispatchRecord> dispatches, boolean manualRequest) {
        if (dispatches.isEmpty()) {
            if (manualRequest) {
                LOGGER.info("No pending debtor notifications found for manual request");
            }
            return 0;
        }

        int processed = 0;
        for (List<NotificationDispatchRecord> batch : groupByDebtAndSequence(dispatches).values()) {
            processBatch(batch);
            processed++;
        }
        return processed;
    }

    private void processBatch(List<NotificationDispatchRecord> batch) {
        NotificationDispatchRecord firstDispatch = batch.getFirst();
        String channels = String.join(", ", batch.stream().map(NotificationDispatchRecord::channel).sorted().toList());
        boolean allChannelSubmissionsSucceeded = true;
        LOGGER.info(
            "Processing debtor notification debtId={} sequence={} scheduledDate={} channels={} provider={} enabledChannels={} emailEnabled={} smsEnabled={}",
            firstDispatch.debtId(),
            firstDispatch.sequenceNumber(),
            firstDispatch.scheduledDate(),
            channels,
            notificationProperties.delivery().provider(),
            notificationProperties.delivery().enabledChannels(),
            notificationProperties.delivery().emailEnabled(),
            notificationProperties.delivery().smsEnabled());

        for (NotificationDispatchRecord dispatch : batch) {
            allChannelSubmissionsSucceeded = sendChannel(dispatch) && allChannelSubmissionsSucceeded;
        }

        if (!allChannelSubmissionsSucceeded) {
            LOGGER.warn(
                "Debtor notification debtId={} sequence={} not completed because at least one channel failed",
                firstDispatch.debtId(),
                firstDispatch.sequenceNumber());
            return;
        }

        if (repository.allNotificationSchedulesFinal(firstDispatch.debtId(), firstDispatch.sequenceNumber())
            && repository.hasSentNotificationChannel(firstDispatch.debtId(), firstDispatch.sequenceNumber())
            && !repository.hasSentBlockchainNotification(firstDispatch.debtId(), firstDispatch.sequenceNumber())) {
            try {
                var transactionHash = blockchainSubmissionService.submitNotificationIfConfigured(
                    firstDispatch.debtId(),
                    firstDispatch.scheduleId(),
                    firstDispatch.sequenceNumber());
                transactionHash.ifPresentOrElse(
                    txHash -> LOGGER.info(
                        "Registered debtor notification on-chain debtId={} sequence={} txHash={}",
                        firstDispatch.debtId(),
                        firstDispatch.sequenceNumber(),
                        txHash),
                    () -> LOGGER.info(
                        "Skipped on-chain debtor notification registration debtId={} sequence={} because blockchain is disabled",
                        firstDispatch.debtId(),
                        firstDispatch.sequenceNumber()));
            } catch (RuntimeException exception) {
                LOGGER.warn(
                    "Could not register debtor notification on-chain debtId={} sequence={}. Notification provider delivery will not be retried.",
                    firstDispatch.debtId(),
                    firstDispatch.sequenceNumber(),
                    exception);
            }
            repository.insertAudit(
                UUID.randomUUID(),
                firstDispatch.debtId(),
                "DEBTOR_NOTIFICATION_SENT",
                Map.of(
                    "sequenceNumber", Integer.toString(firstDispatch.sequenceNumber()),
                    "scheduledDate", firstDispatch.scheduledDate().toString(),
                    "channels", channels,
                    "debtorEmail", firstDispatch.debtorEmail(),
                    "debtorPhone", firstDispatch.debtorPhone()));
        }
    }

    private boolean sendChannel(NotificationDispatchRecord dispatch) {
        if (!notificationProperties.delivery().isChannelEnabled(dispatch.channel())) {
            LOGGER.info(
                "Skipping disabled debtor notification channel debtId={} sequence={} channel={}",
                dispatch.debtId(),
                dispatch.sequenceNumber(),
                dispatch.channel());
            repository.markNotificationScheduleSkipped(
                dispatch.scheduleId(),
                "DISABLED",
                dispatch.channel() + " channel is disabled by configuration");
            return true;
        }

        try {
            LOGGER.info(
                "Sending debtor notification channel debtId={} sequence={} channel={} destination={}",
                dispatch.debtId(),
                dispatch.sequenceNumber(),
                dispatch.channel(),
                maskedDestination(dispatch));
            NotificationSendResult result = notificationSender.send(new NotificationMessage(
                dispatch.debtId(),
                dispatch.scheduleId(),
                dispatch.sequenceNumber(),
                dispatch.scheduledDate(),
                NotificationChannel.valueOf(dispatch.channel()),
                dispatch.debtorEmail(),
                dispatch.debtorPhone()));
            repository.markNotificationScheduleSent(dispatch.scheduleId(), result.provider(), result.messageId());
            LOGGER.info(
                "Debtor notification channel accepted debtId={} sequence={} channel={} provider={} providerMessageId={}",
                dispatch.debtId(),
                dispatch.sequenceNumber(),
                dispatch.channel(),
                result.provider(),
                result.messageId());
            return true;
        } catch (RuntimeException exception) {
            String failureMessage = sanitizeFailureMessage(exception);
            LOGGER.warn(
                "Debtor notification channel failed debtId={} sequence={} channel={} reason={}",
                dispatch.debtId(),
                dispatch.sequenceNumber(),
                dispatch.channel(),
                failureMessage,
                exception);
            repository.markNotificationScheduleFailed(dispatch.scheduleId(), failureMessage);
            return false;
        }
    }

    private static String maskedDestination(NotificationDispatchRecord dispatch) {
        return switch (dispatch.channel()) {
            case "EMAIL" -> maskEmail(dispatch.debtorEmail());
            case "SMS" -> maskPhone(dispatch.debtorPhone());
            default -> "unknown";
        };
    }

    private static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "missing-email";
        }
        int atIndex = email.indexOf('@');
        if (atIndex <= 1) {
            return "***" + email.substring(Math.max(atIndex, 0));
        }
        return email.charAt(0) + "***" + email.substring(atIndex);
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return "missing-phone";
        }
        String digits = phone.replaceAll("\\D", "");
        if (digits.length() <= 4) {
            return "***";
        }
        return "***" + digits.substring(digits.length() - 4);
    }

    private static String sanitizeFailureMessage(RuntimeException exception) {
        Throwable current = exception;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        String message = current.getMessage();
        if (message == null || message.isBlank()) {
            message = exception.getMessage();
        }
        if (message == null || message.isBlank()) {
            return "Notification delivery failed";
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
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
