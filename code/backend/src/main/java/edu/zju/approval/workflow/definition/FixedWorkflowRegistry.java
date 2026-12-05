package edu.zju.approval.workflow.definition;

import edu.zju.approval.application.domain.ApplicationType;

import java.util.Map;

public interface FixedWorkflowRegistry {
    WorkflowPlanDefinition currentFor(ApplicationType businessType);

    WorkflowPlanDefinition getByVersionKey(String versionKey);

    Map<String, WorkflowPlanDefinition> definitions();
}
