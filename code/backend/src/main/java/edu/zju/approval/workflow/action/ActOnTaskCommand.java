package edu.zju.approval.workflow.action;

public record ActOnTaskCommand(long taskId, TaskAction action, String comment, String idempotencyKey) {
    public ActOnTaskCommand {
        if (taskId <= 0 || action == null) {
            throw new IllegalArgumentException("task id and action are required");
        }
        comment = comment == null ? null : comment.trim();
        if (comment != null && comment.isEmpty()) comment = null;
        if (action == TaskAction.REJECT && comment == null) {
            throw new IllegalArgumentException("a rejection comment is required");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 80) {
            throw new IllegalArgumentException("idempotency key must contain 1..80 characters");
        }
        idempotencyKey = idempotencyKey.trim();
    }
}
