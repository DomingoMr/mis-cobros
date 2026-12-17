package com.miscobros.casefile.application;

import com.miscobros.blockchain.config.BlockchainProperties;
import com.miscobros.casefile.api.BlockchainTransactionResponse;
import com.miscobros.casefile.api.CreateCaseFileResponse;
import com.miscobros.casefile.api.CaseFileDetailResponse;
import com.miscobros.casefile.api.CaseFileSummaryResponse;
import com.miscobros.casefile.api.NotificationScheduleItemResponse;
import com.miscobros.casefile.persistence.BlockchainTransactionRecord;
import com.miscobros.casefile.persistence.CaseFileDetailRecord;
import com.miscobros.casefile.persistence.CaseFileRecord;
import com.miscobros.casefile.persistence.CaseFileSummaryRecord;
import com.miscobros.casefile.persistence.NotificationScheduleRecord;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class CaseFileResponseMapper {
    private final BlockchainProperties blockchainProperties;

    public CaseFileResponseMapper(BlockchainProperties blockchainProperties) {
        this.blockchainProperties = blockchainProperties;
    }

    public CreateCaseFileResponse toResponse(CaseFileRecord record) {
        return toResponse(record, List.of());
    }

    public CreateCaseFileResponse toResponse(
        CaseFileRecord record,
        List<NotificationScheduleRecord> notificationSchedule
    ) {
        return new CreateCaseFileResponse(
            record.id(),
            record.status(),
            record.blockchainStatus(),
            record.onchainRecordId(),
            record.commitment(),
            record.transactionHash(),
            blockchainProperties.transactionExplorerUrl(record.transactionHash()),
            record.caseNumber(),
            record.subject(),
            record.procedureType(),
            record.recipientName(),
            record.responseDeadline(),
            record.createdAt(),
            toScheduleResponse(notificationSchedule));
    }

    public CaseFileSummaryResponse toSummaryResponse(
        CaseFileSummaryRecord record,
        List<NotificationScheduleRecord> notificationSchedule
    ) {
        return new CaseFileSummaryResponse(
            record.id(),
            record.caseNumber(),
            record.subject(),
            record.procedureType(),
            record.recipientName(),
            record.responseDeadline(),
            record.status(),
            record.blockchainStatus(),
            record.createdAt(),
            completedNotifications(notificationSchedule),
            pendingNotifications(notificationSchedule));
    }

    public CaseFileDetailResponse toDetailResponse(
        CaseFileDetailRecord record,
        List<NotificationScheduleRecord> notificationSchedule,
        List<BlockchainTransactionRecord> blockchainTransactions
    ) {
        return new CaseFileDetailResponse(
            record.id(),
            record.status(),
            record.blockchainStatus(),
            record.onchainRecordId(),
            record.commitment(),
            record.transactionHash(),
            record.caseNumber(),
            record.procedureType(),
            record.documentCategory(),
            record.subject(),
            record.description(),
            record.responsibleUnit(),
            record.responsiblePerson(),
            record.responseDeadline(),
            record.templateName(),
            record.priority(),
            record.communicationTitle(),
            record.communicationBody(),
            record.createdAt(),
            new CaseFileDetailResponse.RecipientResponse(
                record.recipientName(),
                record.recipientTaxId(),
                record.recipientPostalAddress(),
                record.recipientEmail(),
                record.recipientPhone()),
            new CaseFileDetailResponse.SenderResponse(
                record.issuingAdministration(),
                record.issuingUnit(),
                record.senderEmail(),
                record.senderPhone()),
            completedNotifications(notificationSchedule),
            pendingNotifications(notificationSchedule),
            toBlockchainTransactionResponse(blockchainTransactions),
            toScheduleResponse(notificationSchedule));
    }

    private List<BlockchainTransactionResponse> toBlockchainTransactionResponse(
        List<BlockchainTransactionRecord> blockchainTransactions
    ) {
        return blockchainTransactions.stream()
            .map(record -> new BlockchainTransactionResponse(
                record.id(),
                record.action(),
                record.status(),
                record.chainId(),
                record.contractAddress(),
                record.fromAddress(),
                record.transactionHash(),
                blockchainProperties.transactionExplorerUrl(record.transactionHash()),
                record.errorMessage(),
                record.attempts(),
                record.notificationScheduleId(),
                record.notificationSequenceNumber(),
                record.createdAt(),
                record.updatedAt()))
            .toList();
    }

    private static List<NotificationScheduleItemResponse> toScheduleResponse(
        List<NotificationScheduleRecord> notificationSchedule
    ) {
        Map<ScheduleKey, List<NotificationScheduleRecord>> grouped = new LinkedHashMap<>();
        for (NotificationScheduleRecord record : notificationSchedule) {
            grouped.computeIfAbsent(
                new ScheduleKey(record.sequenceNumber(), record.scheduledDate()),
                ignored -> new ArrayList<>()).add(record);
        }

        return grouped.entrySet().stream()
            .map(entry -> new NotificationScheduleItemResponse(
                entry.getKey().sequenceNumber(),
                entry.getKey().scheduledDate(),
                entry.getValue().stream().map(NotificationScheduleRecord::channel).sorted().toList(),
                statusFor(entry.getValue()),
                timelineStatusFor(entry.getValue())))
            .toList();
    }

    private static String statusFor(List<NotificationScheduleRecord> records) {
        if (records.stream().anyMatch(record -> record.status().equals("DELIVERY_UNKNOWN"))) return "DELIVERY_UNKNOWN";
        if (records.stream().anyMatch(record -> record.status().equals("SENDING"))) return "SENDING";
        if (records.stream().anyMatch(record -> record.status().equals("FAILED_FINAL"))) return "FAILED_FINAL";
        boolean hasSentChannel = records.stream().anyMatch(record -> record.status().equals("SENT"));
        boolean allFinal = records.stream().allMatch(CaseFileResponseMapper::isFinalNotificationStatus);
        if (hasSentChannel && allFinal) {
            return "SENT";
        }

        String firstStatus = records.getFirst().status();
        boolean allSameStatus = records.stream().allMatch(record -> record.status().equals(firstStatus));
        return allSameStatus ? firstStatus : "PARTIAL";
    }

    private static String timelineStatusFor(List<NotificationScheduleRecord> records) {
        if (records.stream().anyMatch(record -> record.status().equals("DELIVERY_UNKNOWN"))) return "UNKNOWN";
        if (records.stream().anyMatch(record -> record.status().equals("SENDING"))) return "PROCESSING";
        if (records.stream().anyMatch(record -> record.status().equals("FAILED_FINAL"))) return "FAILED";
        boolean hasSentChannel = records.stream().anyMatch(record -> record.status().equals("SENT"));
        boolean allFinal = records.stream().allMatch(CaseFileResponseMapper::isFinalNotificationStatus);
        return hasSentChannel && allFinal ? "COMPLETED" : "PENDING";
    }

    private static int completedNotifications(List<NotificationScheduleRecord> notificationSchedule) {
        return recordsBySequence(notificationSchedule).values().stream()
            .filter(records -> records.stream().anyMatch(record -> record.status().equals("SENT"))
                && records.stream().noneMatch(record -> record.status().equals("FAILED_FINAL"))
                && records.stream().allMatch(CaseFileResponseMapper::isFinalNotificationStatus))
            .toList()
            .size();
    }

    private static int pendingNotifications(List<NotificationScheduleRecord> notificationSchedule) {
        return recordsBySequence(notificationSchedule).values().stream()
            .filter(records -> records.stream().anyMatch(record -> !isFinalNotificationStatus(record)))
            .toList()
            .size();
    }

    private static boolean isFinalNotificationStatus(NotificationScheduleRecord record) {
        return record.status().equals("SENT") || record.status().equals("SKIPPED") || record.status().equals("FAILED_FINAL");
    }

    private static Map<Integer, List<NotificationScheduleRecord>> recordsBySequence(
        List<NotificationScheduleRecord> notificationSchedule
    ) {
        return notificationSchedule.stream()
            .collect(LinkedHashMap<Integer, List<NotificationScheduleRecord>>::new,
                (recordsBySequence, record) -> recordsBySequence
                    .computeIfAbsent(record.sequenceNumber(), ignored -> new ArrayList<>())
                    .add(record),
                Map::putAll);
    }

    private record ScheduleKey(int sequenceNumber, LocalDate scheduledDate) {
    }
}
