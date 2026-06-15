package com.miscobros.debt.application;

import com.miscobros.debt.api.CreateDebtResponse;
import com.miscobros.debt.api.NotificationScheduleItemResponse;
import com.miscobros.debt.persistence.DebtClaimRecord;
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
                statusFor(entry.getValue())))
            .toList();
    }

    private static String statusFor(List<NotificationScheduleRecord> records) {
        String firstStatus = records.getFirst().status();
        boolean allSameStatus = records.stream().allMatch(record -> record.status().equals(firstStatus));
        return allSameStatus ? firstStatus : "PARTIAL";
    }

    private record ScheduleKey(int sequenceNumber, LocalDate scheduledDate) {
    }
}
