package edu.zju.approval.workflow.definition;

import edu.zju.approval.application.domain.ApplicationType;

import java.util.List;
import java.util.Map;

public record WorkflowPlanDefinition(WorkflowVersionReference versionReference,
                                     ApplicationType businessType,
                                     List<WorkflowNodeDefinition> nodes,
                                     Map<String, ConditionFieldDefinition> conditionFields) {
    public WorkflowPlanDefinition {
        nodes = nodes == null ? null : List.copyOf(nodes);
        conditionFields = conditionFields == null ? null : Map.copyOf(conditionFields);
    }
}
