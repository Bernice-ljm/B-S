package edu.zju.approval.workflow.definition;

import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefaultFixedWorkflowRegistryTests {
    @Test
    void containsExactImmutableV1Definitions() {
        var registry = new DefaultFixedWorkflowRegistry();

        assertDefinition(registry.currentFor(ApplicationType.PROCUREMENT),
                DefaultFixedWorkflowRegistry.PROCUREMENT_V1,
                List.of(new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"),
                        new FixedDepartmentDutyRule("FINANCE", "FINANCE_APPROVER")));
        assertDefinition(registry.currentFor(ApplicationType.TRAVEL),
                DefaultFixedWorkflowRegistry.TRAVEL_V1,
                List.of(new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER")));
        assertDefinition(registry.currentFor(ApplicationType.REIMBURSEMENT),
                DefaultFixedWorkflowRegistry.REIMBURSEMENT_V1,
                List.of(new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"),
                        new FixedDepartmentDutyRule("FINANCE", "FINANCE_APPROVER")));
        assertThat(registry.definitions()).hasSize(3);
        assertThatThrownBy(() -> registry.definitions().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> registry.currentFor(ApplicationType.CUSTOM))
                .isInstanceOf(WorkflowDefinitionException.class);
        assertThatThrownBy(() -> registry.getByVersionKey("UNKNOWN"))
                .isInstanceOf(WorkflowDefinitionException.class);
    }

    @Test
    void definitionCopiesCollectionsAndValidatorRejectsInvalidSequence() {
        var mutable = new ArrayList<WorkflowNodeDefinition>();
        mutable.add(node(1));
        var definition = new WorkflowPlanDefinition(new FixedWorkflowVersionReference("TEST_V1"),
                ApplicationType.TRAVEL, mutable, Map.of());
        mutable.clear();
        assertThat(definition.nodes()).hasSize(1);
        assertThatThrownBy(() -> definition.nodes().clear())
                .isInstanceOf(UnsupportedOperationException.class);

        var invalid = new WorkflowPlanDefinition(new FixedWorkflowVersionReference("TEST_V2"),
                ApplicationType.TRAVEL, List.of(node(2)), Map.of());
        assertThatThrownBy(() -> new WorkflowDefinitionValidator().validate(invalid))
                .isInstanceOf(WorkflowDefinitionException.class);
    }

    @Test
    void rejectsDuplicateVersionAndBusinessTypeRegistrations() {
        var first = new WorkflowPlanDefinition(new FixedWorkflowVersionReference("DUPLICATE"),
                ApplicationType.PROCUREMENT, List.of(node(1)), Map.of());
        var second = new WorkflowPlanDefinition(new FixedWorkflowVersionReference("DUPLICATE"),
                ApplicationType.TRAVEL, List.of(node(1)), Map.of());
        assertThatThrownBy(() -> new DefaultFixedWorkflowRegistry(
                new WorkflowDefinitionValidator(), List.of(first, second)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicate fixed workflow version");
    }

    private static void assertDefinition(WorkflowPlanDefinition definition, String version,
                                         List<ApproverRuleDefinition> rules) {
        assertThat(((FixedWorkflowVersionReference) definition.versionReference()).versionKey())
                .isEqualTo(version);
        assertThat(definition.nodes()).extracting(WorkflowNodeDefinition::sequenceNo)
                .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, rules.size())
                        .boxed().toList());
        assertThat(definition.nodes()).allMatch(node -> node.approvalMode() == ApprovalMode.SINGLE)
                .allMatch(node -> node.conditionRule() instanceof AlwaysCondition);
        assertThat(definition.nodes()).extracting(WorkflowNodeDefinition::approverRule)
                .containsExactlyElementsOf(rules);
    }

    private static WorkflowNodeDefinition node(int sequence) {
        return new WorkflowNodeDefinition(new FixedWorkflowNodeReference("NODE_" + sequence), sequence,
                "Node " + sequence, ApprovalMode.SINGLE,
                new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"), AlwaysCondition.INSTANCE);
    }
}
