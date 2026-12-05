package edu.zju.approval.workflow.definition;

public record TemplateWorkflowVersionReference(long templateId, long templateVersionId, int versionNo)
        implements WorkflowVersionReference {
    public TemplateWorkflowVersionReference {
        if (templateId <= 0 || templateVersionId <= 0 || versionNo <= 0) {
            throw new IllegalArgumentException("template and version identifiers must be positive");
        }
    }
}
