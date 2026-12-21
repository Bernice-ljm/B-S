package edu.zju.approval.user;

public class UserIdentityException extends RuntimeException {
    public enum Reason { VALIDATION_FAILED, REQUESTED_DEPARTMENT_UNAVAILABLE, REQUESTED_ROLE_UNAVAILABLE, IDENTITY_ALREADY_EXISTS,
        REGISTRATION_DISABLED,
        REGISTRATION_SERVICE_UNAVAILABLE, PROFILE_SERVICE_UNAVAILABLE }
    private final Reason reason;
    public UserIdentityException(Reason reason, String message) { super(message); this.reason = reason; }
    public UserIdentityException(Reason reason, String message, Throwable cause) { super(message, cause); this.reason = reason; }
    public Reason reason() { return reason; }
}
