package edu.zju.approval.workflow.delegation;

public final class DelegationException extends RuntimeException {
    public enum Reason { INVALID_REQUEST, ACCESS_DENIED, NOT_FOUND, CONFLICT }
    private final Reason reason;
    public DelegationException(Reason reason, String message) { super(message); this.reason = reason; }
    public Reason reason() { return reason; }
}
