package edu.zju.approval.workflow.definition;

import edu.zju.approval.application.domain.ApplicationType;

import java.util.HashSet;

public class WorkflowDefinitionValidator {
    public WorkflowPlanDefinition validate(WorkflowPlanDefinition definition) {
        if (definition == null || definition.versionReference() == null || definition.businessType() == null
                || definition.nodes() == null || definition.nodes().isEmpty()
                || definition.conditionFields() == null) {
            invalid("workflow definition is incomplete");
        }
        if (definition.businessType() == ApplicationType.CUSTOM
                != (definition.versionReference() instanceof TemplateWorkflowVersionReference)) {
            invalid("business type and version reference do not match");
        }
        var references = new HashSet<WorkflowNodeReference>();
        for (int i = 0; i < definition.nodes().size(); i++) {
            var node = definition.nodes().get(i);
            if (node == null || node.reference() == null || node.sequenceNo() != i + 1
                    || node.nodeName() == null || node.nodeName().isBlank() || node.nodeName().length() > 100
                    || node.approvalMode() == null || node.approverRule() == null || node.conditionRule() == null
                    || !references.add(node.reference())) {
                invalid("workflow node at position " + (i + 1) + " is invalid");
            }
            if (definition.businessType() == ApplicationType.CUSTOM
                    != (node.reference() instanceof TemplateWorkflowNodeReference)) {
                invalid("node reference does not match workflow source");
            }
            if (definition.businessType() == ApplicationType.CUSTOM
                    && node.approverRule() instanceof FixedDepartmentDutyRule) {
                invalid("custom workflow cannot use a fixed department-duty rule");
            }
        }
        for (var entry : definition.conditionFields().entrySet()) {
            if (entry.getValue() == null || !entry.getKey().equals(entry.getValue().fieldKey())) {
                invalid("condition field map key does not match field definition");
            }
        }
        return definition;
    }

    private static void invalid(String message) {
        throw new WorkflowDefinitionException(WorkflowDefinitionException.Reason.INVALID_DEFINITION, message);
    }
}
