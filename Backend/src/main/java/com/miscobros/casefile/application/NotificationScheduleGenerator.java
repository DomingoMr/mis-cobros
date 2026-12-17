package com.miscobros.casefile.application;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
class NotificationScheduleGenerator {
    private static final int BUSINESS_DAY_INTERVAL = 3;

    List<NotificationScheduleDate> generate(LocalDate creationDate, LocalDate responseDeadline) {
        SchedulePolicy.validateDeadline(creationDate, responseDeadline);
        LocalDate endDate = responseDeadline.isBefore(creationDate) ? creationDate : responseDeadline;
        if (endDate.equals(creationDate)) {
            return List.of(new NotificationScheduleDate(1, creationDate));
        }
        List<NotificationScheduleDate> schedule = new ArrayList<>();

        LocalDate nextDate = creationDate;
        for (int sequenceNumber = 1; sequenceNumber <= SchedulePolicy.MAX_BATCHES; sequenceNumber++) {
            nextDate = addBusinessDays(nextDate, BUSINESS_DAY_INTERVAL);
            if (nextDate.isAfter(endDate)) {
                if (schedule.isEmpty()) {
                    schedule.add(new NotificationScheduleDate(sequenceNumber, endDate));
                }
                return schedule;
            }

            schedule.add(new NotificationScheduleDate(sequenceNumber, nextDate));
        }
        throw new IllegalArgumentException("Notification calendar exceeds the allowed number of batches");
    }

    private static LocalDate addBusinessDays(LocalDate date, int businessDays) {
        LocalDate result = date;
        int remainingBusinessDays = businessDays;
        while (remainingBusinessDays > 0) {
            result = result.plusDays(1);
            if (isBusinessDay(result)) {
                remainingBusinessDays--;
            }
        }
        return result;
    }

    private static boolean isBusinessDay(LocalDate date) {
        return date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY;
    }
}
