package edu.zju.approval.workflow.snapshot;

import edu.zju.approval.workflow.definition.WorkflowPlanDefinition;

import java.time.Instant;
import java.util.Objects;

public record WorkflowDefinitionSnapshot(WorkflowPlanDefinition definition, Instant effectiveAt) {
    public WorkflowDefinitionSnapshot {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(effectiveAt, "effectiveAt");
    }
}
