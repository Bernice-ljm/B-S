package edu.zju.approval.workflow.definition;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.application.draft.DepartmentScope;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.application.draft.WorkflowTemplateStatus;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;

@Component
public class PublishedWorkflowTemplateAdapter {
    private final ObjectMapper objectMapper;
    private final ApproverRuleJsonParser approverRuleParser;
    private final WorkflowDefinitionValidator validator;

    @Autowired
    public PublishedWorkflowTemplateAdapter(ObjectMapper objectMapper) {
        this(objectMapper, new ApproverRuleJsonParser(objectMapper), new WorkflowDefinitionValidator());
    }

    PublishedWorkflowTemplateAdapter(ObjectMapper objectMapper,
                                     ApproverRuleJsonParser approverRuleParser,
                                     WorkflowDefinitionValidator validator) {
        this.objectMapper = objectMapper;
        this.approverRuleParser = approverRuleParser;
        this.validator = validator;
    }

    public WorkflowPlanDefinition adaptForNewSubmission(PublishedTemplateDefinitionData data,
                                                        long applicantDepartmentId) {
        if (data == null || data.header() == null) {
            invalid("template definition data is missing");
        }
        var header = data.header();
        if (header.templateStatus() != WorkflowTemplateStatus.PUBLISHED
                || header.versionStatus() != WorkflowTemplateStatus.PUBLISHED
                || header.publishedAt() == null) {
            throw new WorkflowDefinitionException(WorkflowDefinitionException.Reason.NOT_PUBLISHED,
                    "template and version must both be published with publishedAt");
        }
        validateDepartmentScope(header.departmentScope(), data, applicantDepartmentId);
        if (data.nodes().size() < 2) {
            invalid("custom template must contain at least two nodes");
        }

        var nodes = new java.util.ArrayList<WorkflowNodeDefinition>(data.nodes().size());
        for (int i = 0; i < data.nodes().size(); i++) {
            var row = data.nodes().get(i);
            if (row.templateVersionId() != header.templateVersionId() || row.sequenceNo() != i + 1) {
                invalid("template nodes must belong to the version and have consecutive sequence numbers");
            }
            ApprovalMode approvalMode;
            try {
                approvalMode = ApprovalMode.valueOf(row.approvalMode());
            } catch (RuntimeException ex) {
                throw new WorkflowDefinitionException(WorkflowDefinitionException.Reason.INVALID_DEFINITION,
                        "unknown approval mode: " + row.approvalMode(), ex);
            }
            nodes.add(new WorkflowNodeDefinition(new TemplateWorkflowNodeReference(row.id()),
                    row.sequenceNo(), row.nodeName(), approvalMode,
                    approverRuleParser.parse(row.assigneeRule(), row.dutyKey()),
                    conditionSource(row.conditionRule())));
        }

        var fields = new LinkedHashMap<String, ConditionFieldDefinition>();
        int previousSequence = 0;
        for (var row : data.fields()) {
            if (row.templateVersionId() != header.templateVersionId() || row.sequenceNo() <= previousSequence) {
                invalid("template fields must belong to the version and be stably ordered");
            }
            previousSequence = row.sequenceNo();
            if (row.required() && row.dataType() != TemplateFieldType.ATTACHMENT) {
                var definition = new ConditionFieldDefinition(row.fieldKey(), row.dataType(), true);
                if (fields.put(row.fieldKey(), definition) != null) {
                    invalid("duplicate condition field key: " + row.fieldKey());
                }
            }
        }

        return validator.validate(new WorkflowPlanDefinition(
                new TemplateWorkflowVersionReference(header.templateId(), header.templateVersionId(),
                        header.versionNo()), ApplicationType.CUSTOM, nodes, fields));
    }

    private ConditionRuleSource conditionSource(String rawJson) {
        if (rawJson == null) {
            return AlwaysCondition.INSTANCE;
        }
        if (rawJson.isBlank() || rawJson.length() > 65_535) {
            invalid("condition rule JSON length is invalid");
        }
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            if (root == null || !root.isObject()) {
                invalid("condition rule root must be a JSON object");
            }
            return new JsonConditionRuleSource(rawJson);
        } catch (WorkflowDefinitionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new WorkflowDefinitionException(WorkflowDefinitionException.Reason.INVALID_DEFINITION,
                    "condition rule is not valid JSON", ex);
        }
    }

    private static void validateDepartmentScope(DepartmentScope scope,
                                                PublishedTemplateDefinitionData data,
                                                long applicantDepartmentId) {
        if (scope == null) {
            invalid("published template department_scope is null");
        }
        if (applicantDepartmentId <= 0) {
            throw new WorkflowDefinitionException(WorkflowDefinitionException.Reason.INVALID_RESOLUTION_REQUEST,
                    "applicant department id must be positive");
        }
        if (scope == DepartmentScope.ALL_DEPARTMENTS) {
            if (!data.departmentIds().isEmpty()) {
                invalid("ALL_DEPARTMENTS version must not have department associations");
            }
            return;
        }
        if (data.departmentIds().isEmpty()) {
            invalid("SELECTED_DEPARTMENTS version must have department associations");
        }
        if (!data.departmentIds().contains(applicantDepartmentId)) {
            throw new WorkflowDefinitionException(WorkflowDefinitionException.Reason.DEPARTMENT_NOT_APPLICABLE,
                    "template version is not applicable to department " + applicantDepartmentId);
        }
    }

    private static void invalid(String message) {
        throw new WorkflowDefinitionException(WorkflowDefinitionException.Reason.INVALID_DEFINITION, message);
    }
}
