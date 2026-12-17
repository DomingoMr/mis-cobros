package com.miscobros.casefile.application;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Bounds work derived from a request before allocating a calendar or opening its transaction. */
public final class SchedulePolicy {
    public static final int MAX_HORIZON_DAYS = 366;
    public static final int MAX_BATCHES = 100;

    private SchedulePolicy() { }

    public static void validateDeadline(LocalDate deadline) {
        validateDeadline(LocalDate.now(), deadline);
    }

    public static void validateDeadline(LocalDate referenceDate, LocalDate deadline) {
        if (referenceDate == null || deadline == null) {
            throw new IllegalArgumentException("responseDeadline is required");
        }
        if (ChronoUnit.DAYS.between(referenceDate, deadline) > MAX_HORIZON_DAYS) {
            throw new IllegalArgumentException("responseDeadline must be within the next 366 days");
        }
    }

    public static boolean withinAllowedHorizon(LocalDate deadline) {
        return deadline != null && ChronoUnit.DAYS.between(LocalDate.now(), deadline) <= MAX_HORIZON_DAYS;
    }
}
