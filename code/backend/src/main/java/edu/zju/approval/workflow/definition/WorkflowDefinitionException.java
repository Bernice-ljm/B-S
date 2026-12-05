package edu.zju.approval.workflow.definition;

public class WorkflowDefinitionException extends RuntimeException {
    public enum Reason {
        NOT_FOUND, NOT_PUBLISHED, DEPARTMENT_NOT_APPLICABLE, INVALID_DEFINITION,
        INVALID_APPROVER_RULE, INVALID_RESOLUTION_REQUEST
    }

    private final Reason reason;

    public WorkflowDefinitionException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public WorkflowDefinitionException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
