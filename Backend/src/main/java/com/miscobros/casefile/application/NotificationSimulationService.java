package com.miscobros.casefile.application;

import com.miscobros.blockchain.application.BlockchainSubmissionService;
import com.miscobros.blockchain.config.BlockchainProperties;
import com.miscobros.casefile.api.CaseFileDetailResponse;
import com.miscobros.casefile.persistence.CaseFileRepository;
import com.miscobros.casefile.persistence.NotificationDispatchRecord;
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

    private final CaseFileRepository repository;
    private final BlockchainSubmissionService blockchainSubmissionService;
    private final BlockchainProperties blockchainProperties;
    private final NotificationSender notificationSender;
    private final NotificationDeliveryProperties notificationProperties;
    private final CaseFileQueryService caseFileQueryService;
    private final boolean enabled;
    private final int batchSize;

    NotificationSimulationService(
        CaseFileRepository repository,
        BlockchainSubmissionService blockchainSubmissionService,
        BlockchainProperties blockchainProperties,
        NotificationSender notificationSender,
        NotificationDeliveryProperties notificationProperties,
        CaseFileQueryService caseFileQueryService,
        @Value("${miscobros.notifications.simulation.enabled:false}") boolean enabled,
        @Value("${miscobros.notifications.simulation.batch-size:50}") int batchSize
    ) {
        this.repository = repository;
        this.blockchainSubmissionService = blockchainSubmissionService;
        this.blockchainProperties = blockchainProperties;
        this.notificationSender = notificationSender;
        this.notificationProperties = notificationProperties;
        this.caseFileQueryService = caseFileQueryService;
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
            LOGGER.info("Processed {} due communication notification batch(es)", processed);
        }
        return processed;
    }

    @Transactional
    public CaseFileDetailResponse simulateNextNotification(UUID caseFileId) {
        CaseFileDetailResponse caseFile = caseFileQueryService.getCaseFile(caseFileId);
        if (blockchainProperties.enabled() && !"SENT".equals(caseFile.blockchainStatus())) {
            throw new NotificationBlockchainPreconditionException();
        }
        int processed = processDispatches(repository.findNextNotificationDispatchesByCaseFileId(caseFileId), true);
        LOGGER.info("Manual communication notification request finished for caseFileId={} processedBatches={}", caseFileId, processed);
        return caseFileQueryService.getCaseFile(caseFileId);
    }

    private int processDispatches(List<NotificationDispatchRecord> dispatches, boolean manualRequest) {
        if (dispatches.isEmpty()) {
            if (manualRequest) {
                LOGGER.info("No pending communication notifications found for manual request");
            }
            return 0;
        }

        int processed = 0;
        for (List<NotificationDispatchRecord> batch : groupByCaseFileAndSequence(dispatches).values()) {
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
            "Processing communication notification caseFileId={} sequence={} scheduledDate={} channels={} provider={} enabledChannels={} emailEnabled={} smsEnabled={}",
            firstDispatch.caseFileId(),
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
                "Communication notification caseFileId={} sequence={} not completed because at least one channel failed",
                firstDispatch.caseFileId(),
                firstDispatch.sequenceNumber());
            return;
        }

        if (repository.allNotificationSchedulesFinal(firstDispatch.caseFileId(), firstDispatch.sequenceNumber())
            && repository.hasSentNotificationChannel(firstDispatch.caseFileId(), firstDispatch.sequenceNumber())
            && !repository.hasSentBlockchainNotification(firstDispatch.caseFileId(), firstDispatch.sequenceNumber())) {
            try {
                var transactionHash = blockchainSubmissionService.submitNotificationIfConfigured(
                    firstDispatch.caseFileId(),
                    firstDispatch.scheduleId(),
                    firstDispatch.sequenceNumber());
                transactionHash.ifPresentOrElse(
                    txHash -> LOGGER.info(
                        "Registered communication notification on-chain caseFileId={} sequence={} txHash={}",
                        firstDispatch.caseFileId(),
                        firstDispatch.sequenceNumber(),
                        txHash),
                    () -> LOGGER.info(
                        "Skipped on-chain communication notification registration caseFileId={} sequence={} because blockchain is disabled",
                        firstDispatch.caseFileId(),
                        firstDispatch.sequenceNumber()));
            } catch (RuntimeException exception) {
                LOGGER.warn(
                    "Could not register communication notification on-chain caseFileId={} sequence={}. Notification provider delivery will not be retried.",
                    firstDispatch.caseFileId(),
                    firstDispatch.sequenceNumber(),
                    exception);
            }
            repository.insertAudit(
                UUID.randomUUID(),
                firstDispatch.caseFileId(),
                "CASE_FILE_NOTIFICATION_SENT",
                Map.of(
                    "sequenceNumber", Integer.toString(firstDispatch.sequenceNumber()),
                    "scheduledDate", firstDispatch.scheduledDate().toString(),
                    "channels", channels,
                    "caseNumber", firstDispatch.caseNumber(),
                    "subject", firstDispatch.subject()));
        }
    }

    private boolean sendChannel(NotificationDispatchRecord dispatch) {
        if (!notificationProperties.delivery().isChannelEnabled(dispatch.channel())) {
            LOGGER.info(
                "Skipping disabled communication notification channel caseFileId={} sequence={} channel={}",
                dispatch.caseFileId(),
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
                "Sending communication notification channel caseFileId={} sequence={} channel={} destination={}",
                dispatch.caseFileId(),
                dispatch.sequenceNumber(),
                dispatch.channel(),
                maskedDestination(dispatch));
            NotificationSendResult result = notificationSender.send(new NotificationMessage(
                dispatch.caseFileId(),
                dispatch.scheduleId(),
                dispatch.sequenceNumber(),
                dispatch.scheduledDate(),
                NotificationChannel.valueOf(dispatch.channel()),
                dispatch.recipientEmail(),
                dispatch.recipientPhone(),
                dispatch.caseNumber(),
                dispatch.subject(),
                dispatch.senderEmail(),
                dispatch.senderPhone()));
            repository.markNotificationScheduleSent(dispatch.scheduleId(), result.provider(), result.messageId());
            LOGGER.info(
                "Communication notification channel accepted caseFileId={} sequence={} channel={} provider={} providerMessageId={}",
                dispatch.caseFileId(),
                dispatch.sequenceNumber(),
                dispatch.channel(),
                result.provider(),
                result.messageId());
            return true;
        } catch (RuntimeException exception) {
            String failureMessage = sanitizeFailureMessage(exception);
            LOGGER.warn(
                "Communication notification channel failed caseFileId={} sequence={} channel={} reason={}",
                dispatch.caseFileId(),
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
            case "EMAIL" -> maskEmail(dispatch.recipientEmail());
            case "SMS" -> maskPhone(dispatch.recipientPhone());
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

    private static Map<DispatchKey, List<NotificationDispatchRecord>> groupByCaseFileAndSequence(
        List<NotificationDispatchRecord> dispatches
    ) {
        Map<DispatchKey, List<NotificationDispatchRecord>> grouped = new LinkedHashMap<>();
        for (NotificationDispatchRecord dispatch : dispatches) {
            grouped.computeIfAbsent(
                new DispatchKey(dispatch.caseFileId(), dispatch.sequenceNumber()),
                ignored -> new ArrayList<>()).add(dispatch);
        }
        return grouped;
    }

    private record DispatchKey(UUID caseFileId, int sequenceNumber) {
    }

    public static class NotificationBlockchainPreconditionException extends RuntimeException {
    }
}
