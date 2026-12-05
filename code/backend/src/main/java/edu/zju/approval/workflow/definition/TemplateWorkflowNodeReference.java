package edu.zju.approval.workflow.definition;

public record TemplateWorkflowNodeReference(long templateNodeId) implements WorkflowNodeReference {
    public TemplateWorkflowNodeReference {
        if (templateNodeId <= 0) {
            throw new IllegalArgumentException("template node id must be positive");
        }
    }
}
