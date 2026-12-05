package edu.zju.approval.workflow.definition;

import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public final class DefaultFixedWorkflowRegistry implements FixedWorkflowRegistry {
    public static final String PROCUREMENT_V1 = "PROCUREMENT_WORKFLOW_V1";
    public static final String TRAVEL_V1 = "TRAVEL_WORKFLOW_V1";
    public static final String REIMBURSEMENT_V1 = "REIMBURSEMENT_WORKFLOW_V1";
    private static final String FINANCE_DEPARTMENT_CODE = "FINANCE";
    private static final String FINANCE_APPROVER_DUTY = "FINANCE_APPROVER";

    private final Map<String, WorkflowPlanDefinition> byVersion;
    private final Map<ApplicationType, WorkflowPlanDefinition> current;

    public DefaultFixedWorkflowRegistry() {
        this(new WorkflowDefinitionValidator(), standardDefinitions());
    }

    DefaultFixedWorkflowRegistry(WorkflowDefinitionValidator validator,
                                 List<WorkflowPlanDefinition> definitions) {
        var versions = new LinkedHashMap<String, WorkflowPlanDefinition>();
        var currentVersions = new EnumMap<ApplicationType, WorkflowPlanDefinition>(ApplicationType.class);
        for (var definition : definitions) {
            validator.validate(definition);
            if (!(definition.versionReference() instanceof FixedWorkflowVersionReference reference)) {
                throw new IllegalArgumentException("fixed registry accepts fixed definitions only");
            }
            if (versions.put(reference.versionKey(), definition) != null) {
                throw new IllegalArgumentException("duplicate fixed workflow version: " + reference.versionKey());
            }
            if (currentVersions.put(definition.businessType(), definition) != null) {
                throw new IllegalArgumentException("duplicate current fixed workflow type: " + definition.businessType());
            }
        }
        for (var type : List.of(ApplicationType.PROCUREMENT, ApplicationType.TRAVEL,
                ApplicationType.REIMBURSEMENT)) {
            if (!currentVersions.containsKey(type)) {
                throw new IllegalArgumentException("missing current fixed workflow type: " + type);
            }
        }
        this.byVersion = Map.copyOf(versions);
        this.current = Map.copyOf(currentVersions);
    }

    @Override
    public WorkflowPlanDefinition currentFor(ApplicationType businessType) {
        var definition = current.get(businessType);
        if (definition == null) {
            throw new WorkflowDefinitionException(WorkflowDefinitionException.Reason.NOT_FOUND,
                    "no fixed workflow for business type " + businessType);
        }
        return definition;
    }

    @Override
    public WorkflowPlanDefinition getByVersionKey(String versionKey) {
        var definition = byVersion.get(versionKey);
        if (definition == null) {
            throw new WorkflowDefinitionException(WorkflowDefinitionException.Reason.NOT_FOUND,
                    "unknown fixed workflow version " + versionKey);
        }
        return definition;
    }

    @Override
    public Map<String, WorkflowPlanDefinition> definitions() {
        return byVersion;
    }

    private static List<WorkflowPlanDefinition> standardDefinitions() {
        return List.of(
                fixed(PROCUREMENT_V1, ApplicationType.PROCUREMENT,
                        applicantDepartmentNode("DEPARTMENT_MANAGER_APPROVAL", 1,
                                "部门负责人审批", "DEPARTMENT_MANAGER"),
                        financeNode("FINANCE_APPROVAL", 2, "财务审批")),
                fixed(TRAVEL_V1, ApplicationType.TRAVEL,
                        applicantDepartmentNode("DEPARTMENT_MANAGER_APPROVAL", 1,
                                "部门负责人审批", "DEPARTMENT_MANAGER")),
                fixed(REIMBURSEMENT_V1, ApplicationType.REIMBURSEMENT,
                        applicantDepartmentNode("DEPARTMENT_MANAGER_APPROVAL", 1,
                                "部门负责人审批", "DEPARTMENT_MANAGER"),
                        financeNode("FINANCE_APPROVAL", 2, "财务审批")));
    }

    private static WorkflowPlanDefinition fixed(String key, ApplicationType type,
                                                WorkflowNodeDefinition... nodes) {
        return new WorkflowPlanDefinition(new FixedWorkflowVersionReference(key), type,
                List.of(nodes), Map.of());
    }

    private static WorkflowNodeDefinition applicantDepartmentNode(
            String key, int sequence, String name, String dutyKey) {
        return new WorkflowNodeDefinition(new FixedWorkflowNodeReference(key), sequence, name,
                ApprovalMode.SINGLE, new ApplicantDepartmentDutyRule(dutyKey), AlwaysCondition.INSTANCE);
    }

    private static WorkflowNodeDefinition financeNode(String key, int sequence, String name) {
        return new WorkflowNodeDefinition(new FixedWorkflowNodeReference(key), sequence, name,
                ApprovalMode.SINGLE,
                new FixedDepartmentDutyRule(FINANCE_DEPARTMENT_CODE, FINANCE_APPROVER_DUTY),
                AlwaysCondition.INSTANCE);
    }
}
