package com.miscobros.notification.application;

public class NotificationSendException extends RuntimeException {
    public enum Outcome {
        RETRYABLE_REJECTION,
        PERMANENT_REJECTION,
        UNKNOWN
    }

    private final Outcome outcome;

    public NotificationSendException(String message, Throwable cause) {
        this(message, cause, Outcome.UNKNOWN);
    }

    public NotificationSendException(String message) {
        this(message, null, Outcome.UNKNOWN);
    }

    public NotificationSendException(String message, Outcome outcome) {
        this(message, null, outcome);
    }

    public NotificationSendException(String message, Throwable cause, Outcome outcome) {
        super(message, cause);
        this.outcome = java.util.Objects.requireNonNull(outcome, "outcome");
    }

    public Outcome outcome() {
        return outcome;
    }
}
