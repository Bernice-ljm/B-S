package edu.zju.approval.workflow.definition;

public sealed interface WorkflowNodeReference
        permits FixedWorkflowNodeReference, TemplateWorkflowNodeReference {
}
