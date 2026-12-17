package edu.zju.approval.statistics;

public class DepartmentStatisticsException extends RuntimeException {
    private final Reason reason;

    public DepartmentStatisticsException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public enum Reason {
        ACCESS_DENIED,
        INVALID_QUERY
    }
}
