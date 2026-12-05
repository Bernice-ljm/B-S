package edu.zju.approval.workflow.definition;

public sealed interface WorkflowVersionReference
        permits FixedWorkflowVersionReference, TemplateWorkflowVersionReference {
}
