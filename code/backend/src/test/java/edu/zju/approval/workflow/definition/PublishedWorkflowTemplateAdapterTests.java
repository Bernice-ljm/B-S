package edu.zju.approval.workflow.definition;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.draft.DepartmentScope;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.application.draft.WorkflowTemplateStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublishedWorkflowTemplateAdapterTests {
    private final PublishedWorkflowTemplateAdapter adapter =
            new PublishedWorkflowTemplateAdapter(new ObjectMapper());

    @Test
    void adaptsPublishedTemplateAndExcludesOptionalAndAttachmentFields() {
        var sourceNodes = new ArrayList<>(validNodes());
        var data = data(DepartmentScope.SELECTED_DEPARTMENTS, List.of(8L), sourceNodes,
                List.of(field(1, "amount", TemplateFieldType.DECIMAL, true),
                        field(2, "optional", TemplateFieldType.TEXT, false),
                        field(3, "receipt", TemplateFieldType.ATTACHMENT, true)));

        var definition = adapter.adaptForNewSubmission(data, 8);
        sourceNodes.clear();

        assertThat(definition.nodes()).hasSize(2);
        assertThat(definition.nodes().getFirst().approverRule())
                .isEqualTo(new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"));
        assertThat(definition.nodes().get(1).approverRule()).isEqualTo(new DirectUserRule(99));
        assertThat(definition.nodes().getFirst().conditionRule()).isInstanceOf(AlwaysCondition.class);
        assertThat(definition.nodes().get(1).conditionRule())
                .isEqualTo(new JsonConditionRuleSource("{\"field\":\"amount\"}"));
        assertThat(definition.conditionFields()).containsOnlyKeys("amount");
        assertThatThrownBy(() -> definition.conditionFields().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void enforcesPublicationDepartmentAndMinimumNodeRules() {
        assertInvalid(data(DepartmentScope.SELECTED_DEPARTMENTS, List.of(), validNodes(), List.of()), 8);
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(
                data(DepartmentScope.SELECTED_DEPARTMENTS, List.of(8L), validNodes(), List.of()), 9))
                .isInstanceOf(WorkflowDefinitionException.class)
                .extracting(ex -> ((WorkflowDefinitionException) ex).reason())
                .isEqualTo(WorkflowDefinitionException.Reason.DEPARTMENT_NOT_APPLICABLE);
        assertInvalid(data(DepartmentScope.ALL_DEPARTMENTS, List.of(8L), validNodes(), List.of()), 8);
        assertInvalid(data(DepartmentScope.ALL_DEPARTMENTS, List.of(), validNodes().subList(0, 1), List.of()), 8);

        var draftHeader = new PublishedTemplateHeader(10, "T", "Template",
                WorkflowTemplateStatus.DRAFT, 20, 1, WorkflowTemplateStatus.PUBLISHED,
                DepartmentScope.ALL_DEPARTMENTS, LocalDateTime.now());
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(
                new PublishedTemplateDefinitionData(draftHeader, List.of(), List.of(), validNodes()), 8))
                .isInstanceOf(WorkflowDefinitionException.class)
                .extracting(ex -> ((WorkflowDefinitionException) ex).reason())
                .isEqualTo(WorkflowDefinitionException.Reason.NOT_PUBLISHED);

        var missingPublishedAt = new PublishedTemplateHeader(10, "T", "Template",
                WorkflowTemplateStatus.PUBLISHED, 20, 1, WorkflowTemplateStatus.PUBLISHED,
                DepartmentScope.ALL_DEPARTMENTS, null);
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(
                new PublishedTemplateDefinitionData(missingPublishedAt, List.of(), List.of(), validNodes()), 8))
                .isInstanceOf(WorkflowDefinitionException.class)
                .extracting(ex -> ((WorkflowDefinitionException) ex).reason())
                .isEqualTo(WorkflowDefinitionException.Reason.NOT_PUBLISHED);
    }

    @Test
    void rejectsBrokenOrderingModesRulesAndConditionJson() {
        var broken = new ArrayList<>(validNodes());
        broken.set(1, new PublishedTemplateNodeRow(32, 20, 3, "N2", "SINGLE", "DIRECT_USER",
                "{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":99}", null));
        assertInvalid(data(DepartmentScope.ALL_DEPARTMENTS, List.of(), broken, List.of()), 8);

        broken = new ArrayList<>(validNodes());
        broken.set(1, new PublishedTemplateNodeRow(32, 20, 2, "N2", "UNKNOWN", "DIRECT_USER",
                "{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":99}", null));
        assertInvalid(data(DepartmentScope.ALL_DEPARTMENTS, List.of(), broken, List.of()), 8);

        broken = new ArrayList<>(validNodes());
        broken.set(1, new PublishedTemplateNodeRow(32, 20, 2, "N2", "SINGLE", "DIRECT_USER",
                "{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":99}", "[]"));
        assertInvalid(data(DepartmentScope.ALL_DEPARTMENTS, List.of(), broken, List.of()), 8);
    }

    private static PublishedTemplateDefinitionData data(DepartmentScope scope, List<Long> departments,
                                                        List<PublishedTemplateNodeRow> nodes,
                                                        List<PublishedTemplateFieldRow> fields) {
        return new PublishedTemplateDefinitionData(new PublishedTemplateHeader(10, "T", "Template",
                WorkflowTemplateStatus.PUBLISHED, 20, 1, WorkflowTemplateStatus.PUBLISHED,
                scope, LocalDateTime.of(2026, 1, 1, 0, 0)), departments, fields, nodes);
    }

    private static List<PublishedTemplateNodeRow> validNodes() {
        return List.of(
                new PublishedTemplateNodeRow(31, 20, 1, "N1", "ALL", "DEPARTMENT_MANAGER",
                        "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}", null),
                new PublishedTemplateNodeRow(32, 20, 2, "N2", "ANY_ONE", "DIRECT_USER",
                        "{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":99}",
                        "{\"field\":\"amount\"}"));
    }

    private static PublishedTemplateFieldRow field(int sequence, String key, TemplateFieldType type,
                                                   boolean required) {
        return new PublishedTemplateFieldRow(100 + sequence, 20, key, type, required, sequence);
    }

    private void assertInvalid(PublishedTemplateDefinitionData data, long departmentId) {
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(data, departmentId))
                .isInstanceOf(WorkflowDefinitionException.class);
    }
}
