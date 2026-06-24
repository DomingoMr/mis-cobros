package com.miscobros.debt.application;

import com.miscobros.debt.api.BlockchainTransactionResponse;
import com.miscobros.debt.api.CreateDebtResponse;
import com.miscobros.debt.api.DebtDetailResponse;
import com.miscobros.debt.api.DebtSummaryResponse;
import com.miscobros.debt.api.NotificationScheduleItemResponse;
import com.miscobros.debt.persistence.BlockchainTransactionRecord;
import com.miscobros.debt.persistence.DebtClaimDetailRecord;
import com.miscobros.debt.persistence.DebtClaimRecord;
import com.miscobros.debt.persistence.DebtClaimSummaryRecord;
import com.miscobros.debt.persistence.NotificationScheduleRecord;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DebtResponseMapper {
    private DebtResponseMapper() {
    }

    public static CreateDebtResponse toResponse(DebtClaimRecord record) {
        return toResponse(record, List.of());
    }

    public static CreateDebtResponse toResponse(
        DebtClaimRecord record,
        List<NotificationScheduleRecord> notificationSchedule
    ) {
        return new CreateDebtResponse(
            record.id(),
            record.status(),
            record.blockchainStatus(),
            record.onchainDebtId(),
            record.commitment(),
            record.transactionHash(),
            record.amount(),
            record.originDate(),
            record.createdAt(),
            toScheduleResponse(notificationSchedule));
    }

    public static DebtSummaryResponse toSummaryResponse(
        DebtClaimSummaryRecord record,
        List<NotificationScheduleRecord> notificationSchedule
    ) {
        return new DebtSummaryResponse(
            record.id(),
            record.debtorName(),
            record.amount(),
            record.originDate(),
            record.status(),
            record.blockchainStatus(),
            record.createdAt(),
            completedNotifications(notificationSchedule),
            pendingNotifications(notificationSchedule));
    }

    public static DebtDetailResponse toDetailResponse(
        DebtClaimDetailRecord record,
        List<NotificationScheduleRecord> notificationSchedule,
        List<BlockchainTransactionRecord> blockchainTransactions
    ) {
        return new DebtDetailResponse(
            record.id(),
            record.status(),
            record.blockchainStatus(),
            record.onchainDebtId(),
            record.commitment(),
            record.transactionHash(),
            record.amount(),
            record.originDate(),
            record.reason(),
            record.createdAt(),
            new DebtDetailResponse.DebtorResponse(
                record.debtorName(),
                record.debtorTaxId(),
                record.debtorPostalAddress(),
                record.debtorEmail(),
                record.debtorPhone()),
            new DebtDetailResponse.CreditorResponse(
                record.creditorEmail(),
                record.creditorPhone(),
                record.creditorIban()),
            completedNotifications(notificationSchedule),
            pendingNotifications(notificationSchedule),
            toBlockchainTransactionResponse(blockchainTransactions),
            toScheduleResponse(notificationSchedule));
    }

    private static List<BlockchainTransactionResponse> toBlockchainTransactionResponse(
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
        boolean hasSentChannel = records.stream().anyMatch(record -> record.status().equals("SENT"));
        boolean allFinal = records.stream().allMatch(DebtResponseMapper::isFinalNotificationStatus);
        if (hasSentChannel && allFinal) {
            return "SENT";
        }

        String firstStatus = records.getFirst().status();
        boolean allSameStatus = records.stream().allMatch(record -> record.status().equals(firstStatus));
        return allSameStatus ? firstStatus : "PARTIAL";
    }

    private static String timelineStatusFor(List<NotificationScheduleRecord> records) {
        boolean hasSentChannel = records.stream().anyMatch(record -> record.status().equals("SENT"));
        boolean allFinal = records.stream().allMatch(DebtResponseMapper::isFinalNotificationStatus);
        return hasSentChannel && allFinal ? "COMPLETED" : "PENDING";
    }

    private static int completedNotifications(List<NotificationScheduleRecord> notificationSchedule) {
        return recordsBySequence(notificationSchedule).values().stream()
            .filter(records -> records.stream().anyMatch(record -> record.status().equals("SENT"))
                && records.stream().allMatch(DebtResponseMapper::isFinalNotificationStatus))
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
        return record.status().equals("SENT") || record.status().equals("SKIPPED");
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
