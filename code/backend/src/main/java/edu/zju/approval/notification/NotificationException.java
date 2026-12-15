package edu.zju.approval.notification;

public class NotificationException extends RuntimeException {
    private final Reason reason;

    private NotificationException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() { return reason; }

    static NotificationException invalid(String message) {
        return new NotificationException(Reason.INVALID_QUERY, message);
    }

    static NotificationException notFound() {
        return new NotificationException(Reason.NOT_FOUND, "notification was not found");
    }

    public enum Reason { INVALID_QUERY, NOT_FOUND }
}
