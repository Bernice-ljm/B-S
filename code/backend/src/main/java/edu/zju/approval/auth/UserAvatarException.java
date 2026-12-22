package edu.zju.approval.auth;

public class UserAvatarException extends RuntimeException {
    public enum Reason {
        INVALID_FILE,
        TOO_LARGE,
        NOT_FOUND,
        STORAGE_UNAVAILABLE
    }

    private final Reason reason;

    public UserAvatarException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public UserAvatarException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
