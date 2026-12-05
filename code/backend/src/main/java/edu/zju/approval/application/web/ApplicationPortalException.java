package edu.zju.approval.application.web;

public final class ApplicationPortalException extends RuntimeException {
    public enum Reason { NOT_FOUND, ACCESS_DENIED, INVALID_REQUEST, TEMPLATE_UNAVAILABLE, PERSISTENCE_CONFLICT }
    private final Reason reason;
    public ApplicationPortalException(Reason reason, String message) {
        super(message); this.reason = reason;
    }
    public Reason reason() { return reason; }
}
