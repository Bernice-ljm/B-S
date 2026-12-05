package edu.zju.approval.workflow.snapshot;

public final class SnapshotCodecException extends RuntimeException {
    public enum Reason {
        JSON_FORMAT,
        SCHEMA_VERSION,
        STRUCTURE,
        UNSUPPORTED_TYPE,
        SEMANTIC_VALIDATION,
        HASH_MISMATCH
    }

    private final Reason reason;

    public SnapshotCodecException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public SnapshotCodecException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
