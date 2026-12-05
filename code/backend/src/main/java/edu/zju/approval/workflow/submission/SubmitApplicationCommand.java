package edu.zju.approval.workflow.submission;

public record SubmitApplicationCommand(long applicationId, int expectedDraftVersion,
                                       String idempotencyKey) {
    public SubmitApplicationCommand {
        if (applicationId <= 0 || expectedDraftVersion < 0) {
            throw new IllegalArgumentException("application id and draft version are invalid");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 80) {
            throw new IllegalArgumentException("idempotency key must contain 1..80 characters");
        }
    }
}
