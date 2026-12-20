package edu.zju.approval.attachment;

public class AttachmentException extends RuntimeException {
    public enum Reason { INVALID_FILE, TOO_LARGE, LIMIT_EXCEEDED, NOT_FOUND, ACCESS_DENIED, NOT_DRAFT,
        ALREADY_BOUND, INVALID_BINDING, STORAGE_UNAVAILABLE, PERSISTENCE_CONFLICT }
    private final Reason reason;
    public AttachmentException(Reason reason, String message) { super(message); this.reason = reason; }
    public Reason reason() { return reason; }
}
