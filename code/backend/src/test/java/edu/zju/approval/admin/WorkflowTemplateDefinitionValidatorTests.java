package edu.zju.approval.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkflowTemplateDefinitionValidatorTests {
    private final WorkflowTemplateDefinitionValidator validator =
            new WorkflowTemplateDefinitionValidator(new ObjectMapper());

    @Test
    void acceptsExistingApproverAndConditionJsonContracts() {
        var request = definition(List.of(
                node("申请人部门负责人", "DEPARTMENT_MANAGER", null),
                node("指定复核人", "DIRECT_USER", null)),
                List.of(new WorkflowTemplateDefinitionRequest.Field("purpose", "事由", "TEXT", true, null)));

        validator.validatePublish(request);
    }

    @Test
    void rejectsUnknownApproverRuleFields() {
        var nodes = List.of(
                new WorkflowTemplateDefinitionRequest.Node("节点一", "SINGLE", "DEPARTMENT_MANAGER",
                        "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\",\"extra\":true}", null),
                node("节点二", "DIRECT_USER", null));

        assertEquals(AdminManagementException.Reason.WORKFLOW_TEMPLATE_INVALID,
                assertThrows(AdminManagementException.class,
                        () -> validator.validatePublish(definition(nodes, List.of()))).reason());
    }

    @Test
    void rejectsConditionReferencesToMissingOrNonComparableFields() {
        var nodes = List.of(
                node("条件节点", "DEPARTMENT_MANAGER", "{\"schemaVersion\":1,\"root\":{\"type\":\"COMPARISON\",\"field\":\"missing\",\"operator\":\"EQ\",\"value\":\"x\"}}"),
                node("节点二", "DIRECT_USER", null));

        assertEquals(AdminManagementException.Reason.WORKFLOW_TEMPLATE_INVALID,
                assertThrows(AdminManagementException.class,
                        () -> validator.validatePublish(definition(nodes, List.of()))).reason());
    }

    @Test
    void rejectsPublishingWithFewerThanTwoNodesOrMissingSelectedDepartments() {
        var oneNode = definition(List.of(node("唯一节点", "DEPARTMENT_MANAGER", null)), List.of());
        assertThrows(AdminManagementException.class, () -> validator.validatePublish(oneNode));

        var noDepartment = new WorkflowTemplateDefinitionRequest("模板", null, "SELECTED_DEPARTMENTS",
                List.of(), List.of(), List.of(node("一", "DEPARTMENT_MANAGER", null),
                node("二", "DIRECT_USER", null)), null, "key");
        assertThrows(AdminManagementException.class, () -> validator.validatePublish(noDepartment));
    }

    private static WorkflowTemplateDefinitionRequest definition(
            List<WorkflowTemplateDefinitionRequest.Node> nodes,
            List<WorkflowTemplateDefinitionRequest.Field> fields) {
        return new WorkflowTemplateDefinitionRequest("模板", null, "ALL_DEPARTMENTS",
                List.of(), fields, nodes, null, "key");
    }

    private static WorkflowTemplateDefinitionRequest.Node node(String name, String duty, String condition) {
        String rule = "DIRECT_USER".equals(duty)
                ? "{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":2}"
                : "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}";
        return new WorkflowTemplateDefinitionRequest.Node(name, "SINGLE", duty, rule, condition);
    }
}
