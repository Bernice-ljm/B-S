package edu.zju.approval.workflow.submission;

public final class WorkflowSubmissionException extends RuntimeException {
    public enum Reason {
        APPLICATION_NOT_FOUND,
        ACTOR_NOT_APPLICANT,
        APPLICATION_NOT_DRAFT,
        DRAFT_VERSION_CONFLICT,
        DRAFT_CHANGED_DURING_SUBMISSION,
        IDEMPOTENCY_CONFLICT,
        IDEMPOTENCY_IN_PROGRESS,
        IDEMPOTENCY_RESULT_INVALID,
        NO_APPLICABLE_NODE,
        APPROVER_RESOLUTION_FAILED,
        APPROVER_CARDINALITY_INVALID,
        PERSISTENCE_CONFLICT
    }

    private final Reason reason;

    public WorkflowSubmissionException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public WorkflowSubmissionException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}
