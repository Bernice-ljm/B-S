package edu.zju.approval.workflow.definition;

public record FixedWorkflowVersionReference(String versionKey) implements WorkflowVersionReference {
    public FixedWorkflowVersionReference {
        if (versionKey == null || versionKey.isBlank() || versionKey.length() > 64) {
            throw new IllegalArgumentException("fixed workflow version key must contain 1..64 characters");
        }
    }
}
