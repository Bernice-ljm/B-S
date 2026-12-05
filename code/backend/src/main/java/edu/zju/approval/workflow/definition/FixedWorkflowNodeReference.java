package edu.zju.approval.workflow.definition;

public record FixedWorkflowNodeReference(String nodeKey) implements WorkflowNodeReference {
    public FixedWorkflowNodeReference {
        if (nodeKey == null || nodeKey.isBlank() || nodeKey.length() > 64) {
            throw new IllegalArgumentException("fixed workflow node key must contain 1..64 characters");
        }
    }
}
