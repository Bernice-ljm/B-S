package edu.zju.approval.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.draft.DepartmentScope;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.application.draft.TemplateFieldValidation;
import edu.zju.approval.workflow.definition.ApproverRuleJsonParser;
import edu.zju.approval.workflow.definition.ConditionFieldDefinition;
import edu.zju.approval.workflow.definition.JsonConditionRuleSource;
import edu.zju.approval.workflow.definition.condition.ConditionExpressionParser;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import edu.zju.approval.workflow.definition.DirectUsersRule;

import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;

import static edu.zju.approval.admin.AdminManagementException.Reason.WORKFLOW_TEMPLATE_INVALID;

final class WorkflowTemplateDefinitionValidator {
    private final ObjectMapper json;
    private final ApproverRuleJsonParser approvers;
    private final ConditionExpressionParser conditions;

    WorkflowTemplateDefinitionValidator(ObjectMapper json) {
        this.json = json;
        this.approvers = new ApproverRuleJsonParser(json);
        this.conditions = new ConditionExpressionParser(json);
    }

    DepartmentScope scope(String raw) {
        try { return DepartmentScope.valueOf(raw); }
        catch (RuntimeException ex) { throw invalid("departmentScope must be ALL_DEPARTMENTS or SELECTED_DEPARTMENTS"); }
    }

    void validateDraft(WorkflowTemplateDefinitionRequest request) {
        if (request == null || request.fields() == null || request.nodes() == null) {
            throw invalid("fields and nodes must be provided as arrays");
        }
        for (var field : request.fields()) {
            if (field == null || field.fieldKey() == null || !field.fieldKey().matches("[A-Za-z][A-Za-z0-9_]{0,63}"))
                throw invalid("fieldKey must start with an ASCII letter and contain only letters, digits, and underscores");
        }
        unique(request.fields().stream().map(WorkflowTemplateDefinitionRequest.Field::fieldKey).toList(), "fieldKey");
        var conditionFields = new LinkedHashMap<String, ConditionFieldDefinition>();
        for (var field : request.fields()) {
            if (field == null) throw invalid("template field cannot be null");
            TemplateFieldType type;
            try { type = TemplateFieldType.valueOf(field.dataType()); }
            catch (RuntimeException ex) { throw invalid("unsupported field dataType: " + field.dataType()); }
            try { TemplateFieldValidation.parseRule(type, field.validationRule()); }
            catch (RuntimeException ex) { throw invalid("invalid validationRule for field " + field.fieldKey() + ": " + ex.getMessage()); }
            if (field.required() && type != TemplateFieldType.ATTACHMENT && type != TemplateFieldType.SELECT) {
                conditionFields.put(field.fieldKey(), new ConditionFieldDefinition(field.fieldKey(), type, true));
            }
        }
        for (var node : request.nodes()) {
            if (node == null) throw invalid("template node cannot be null");
            ApprovalMode approvalMode;
            try { approvalMode = ApprovalMode.valueOf(node.approvalMode()); }
            catch (RuntimeException ex) { throw invalid("unknown approvalMode on node " + node.nodeName()); }
            try {
                var rule = approvers.parse(node.assigneeRule(), node.dutyKey());
                if ((approvalMode == ApprovalMode.SINGLE) == (rule instanceof DirectUsersRule)) {
                    throw invalid("SINGLE requires a single-user rule and ALL/ANY_ONE require DIRECT_USERS on node "
                            + node.nodeName());
                }
            }
            catch (RuntimeException ex) { throw invalid("invalid assigneeRule on node " + node.nodeName() + ": " + ex.getMessage()); }
            if (node.conditionRule() != null) {
                try {
                    conditions.parse(new JsonConditionRuleSource(node.conditionRule()), conditionFields);
                } catch (RuntimeException ex) {
                    throw invalid("invalid conditionRule on node " + node.nodeName() + ": " + ex.getMessage());
                }
            }
        }
    }

    void validatePublish(WorkflowTemplateDefinitionRequest request) {
        validateDraft(request);
        if (request.nodes().size() < 2) throw invalid("a published custom workflow requires at least two nodes");
        DepartmentScope scope = scope(request.departmentScope());
        var ids = request.departmentIds() == null ? List.<Long>of() : request.departmentIds();
        if (scope == DepartmentScope.ALL_DEPARTMENTS && !ids.isEmpty()) {
            throw invalid("ALL_DEPARTMENTS templates must not contain departmentIds");
        }
        if (scope == DepartmentScope.SELECTED_DEPARTMENTS && ids.isEmpty()) {
            throw invalid("SELECTED_DEPARTMENTS templates require at least one department");
        }
        if (ids.stream().anyMatch(id -> id == null || id <= 0) || new HashSet<>(ids).size() != ids.size()) {
            throw invalid("departmentIds must contain distinct positive IDs");
        }
    }

    String json(String raw, String field) {
        if (raw == null) return null;
        parseJson(raw, field);
        return raw;
    }

    private void parseJson(String raw, String field) {
        try {
            if (raw == null || raw.isBlank() || json.readTree(raw) == null) throw invalid(field + " must be valid non-empty JSON");
        } catch (AdminManagementException ex) { throw ex; }
        catch (Exception ex) { throw invalid(field + " must be valid JSON"); }
    }

    private static void unique(List<String> values, String field) {
        var seen = new HashSet<String>();
        for (String value : values) if (value == null || value.isBlank() || !seen.add(value.trim().toLowerCase(java.util.Locale.ROOT)))
            throw invalid(field + " values must be non-empty and unique");
    }

    private static AdminManagementException invalid(String message) {
        return new AdminManagementException(WORKFLOW_TEMPLATE_INVALID, message);
    }
}
