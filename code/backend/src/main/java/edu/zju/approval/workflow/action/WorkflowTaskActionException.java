package edu.zju.approval.workflow.action;

public final class WorkflowTaskActionException extends RuntimeException {
    public enum Reason {
        INVALID_QUERY, TASK_NOT_FOUND,
        RELATIONSHIP_CONFLICT,
        ACTOR_NOT_ASSIGNEE,
        SELF_APPROVAL_FORBIDDEN,
        WORKFLOW_NOT_PENDING,
        TASK_NOT_ACTIONABLE,
        SNAPSHOT_INVALID,
        ASSIGNEE_SNAPSHOT_INVALID,
        NEXT_TASK_ALREADY_EXISTS,
        IDEMPOTENCY_CONFLICT,
        IDEMPOTENCY_IN_PROGRESS,
        IDEMPOTENCY_RESULT_INVALID,
        PERSISTENCE_CONFLICT
    }

    private final Reason reason;

    public WorkflowTaskActionException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public WorkflowTaskActionException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}
