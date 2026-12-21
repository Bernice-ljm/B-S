package edu.zju.approval.workflow.snapshot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.workflow.definition.AlwaysCondition;
import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.definition.ApproverRuleDefinition;
import edu.zju.approval.workflow.definition.ConditionFieldDefinition;
import edu.zju.approval.workflow.definition.ConditionRuleSource;
import edu.zju.approval.workflow.definition.DirectUserRule;
import edu.zju.approval.workflow.definition.DirectUsersRule;
import edu.zju.approval.workflow.definition.FixedDepartmentDutyRule;
import edu.zju.approval.workflow.definition.FixedWorkflowNodeReference;
import edu.zju.approval.workflow.definition.FixedWorkflowVersionReference;
import edu.zju.approval.workflow.definition.JsonConditionRuleSource;
import edu.zju.approval.workflow.definition.TemplateWorkflowNodeReference;
import edu.zju.approval.workflow.definition.TemplateWorkflowVersionReference;
import edu.zju.approval.workflow.definition.WorkflowDefinitionValidator;
import edu.zju.approval.workflow.definition.WorkflowNodeDefinition;
import edu.zju.approval.workflow.definition.WorkflowNodeReference;
import edu.zju.approval.workflow.definition.WorkflowPlanDefinition;
import edu.zju.approval.workflow.definition.WorkflowVersionReference;
import edu.zju.approval.workflow.definition.condition.ConditionExpression;
import edu.zju.approval.workflow.definition.condition.ConditionExpressionParser;
import edu.zju.approval.workflow.definition.condition.ConditionValue;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static edu.zju.approval.workflow.snapshot.SnapshotCodecException.Reason;

@Component
public final class WorkflowSnapshotCodec extends WorkflowSnapshotJsonSupport {
    public static final int SCHEMA_VERSION = 1;

    private static final Set<String> DEFINITION_FIELDS = Set.of(
            "schemaVersion", "businessType", "source", "effectiveAt", "conditionFields", "nodes");
    private static final Set<String> RULE_FIELDS = Set.of(
            "schemaVersion", "definitionHash", "nodeDefinitionHash", "source", "nodeReference",
            "sequenceNo", "nodeName", "approvalMode", "approverRule", "condition", "conditionResult");
    private static final Set<String> NODE_FIELDS = Set.of(
            "nodeReference", "sequenceNo", "nodeName", "approvalMode", "approverRule", "condition");
    private static final Set<String> CONDITION_FIELD_FIELDS = Set.of("fieldKey", "dataType", "required");
    private static final Set<String> FIXED_SOURCE_FIELDS = Set.of("type", "fixedWorkflowVersionKey");
    private static final Set<String> TEMPLATE_SOURCE_FIELDS = Set.of(
            "type", "templateId", "templateVersionId", "versionNo");
    private static final Set<String> FIXED_NODE_FIELDS = Set.of("type", "nodeKey");
    private static final Set<String> TEMPLATE_NODE_FIELDS = Set.of("type", "templateNodeId");
    private static final Set<String> APPLICANT_DUTY_FIELDS = Set.of("type", "dutyKey");
    private static final Set<String> FIXED_DUTY_FIELDS = Set.of("type", "departmentCode", "dutyKey");
    private static final Set<String> DIRECT_USER_FIELDS = Set.of("type", "userId");
    private static final Set<String> DIRECT_USERS_FIELDS = Set.of("type", "userIds");

    private final WorkflowDefinitionValidator definitionValidator = new WorkflowDefinitionValidator();
    private final WorkflowConditionSnapshotCodec conditionCodec;

    public WorkflowSnapshotCodec(ObjectMapper objectMapper) {
        super(objectMapper);
        this.conditionCodec = new WorkflowConditionSnapshotCodec(this.objectMapper);
    }

    public WorkflowDefinitionSnapshot freezeDefinition(WorkflowPlanDefinition definition, Instant effectiveAt) {
        try {
            definitionValidator.validate(definition);
            var snapshot = new WorkflowDefinitionSnapshot(definition, effectiveAt);
            definitionDocument(snapshot);
            return snapshot;
        } catch (SnapshotCodecException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw failure(Reason.SEMANTIC_VALIDATION, "workflow definition cannot be snapshotted", ex);
        }
    }

    public String writeDefinition(WorkflowDefinitionSnapshot snapshot) {
        return canonicalString(definitionDocument(snapshot));
    }

    public String definitionHash(WorkflowDefinitionSnapshot snapshot) {
        return sha256(writeDefinition(snapshot));
    }

    public WorkflowDefinitionSnapshot readDefinition(String json) {
        JsonNode root = readObject(json, "definition snapshot");
        exactFields(root, DEFINITION_FIELDS, "definition snapshot");
        requireVersion(root);
        try {
            ApplicationType businessType = enumValue(root, "businessType", ApplicationType.class);
            WorkflowVersionReference source = readSource(requiredObject(root, "source"));
            Instant effectiveAt = canonicalInstant(requiredText(root, "effectiveAt"));
            Map<String, ConditionFieldDefinition> fields = readConditionFields(requiredArray(root, "conditionFields"));
            List<WorkflowNodeDefinition> nodes = readNodes(requiredArray(root, "nodes"), fields);
            return freezeDefinition(new WorkflowPlanDefinition(source, businessType, nodes, fields), effectiveAt);
        } catch (SnapshotCodecException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw failure(Reason.SEMANTIC_VALIDATION, "definition snapshot has invalid business semantics", ex);
        }
    }

    public WorkflowNodeRuleSnapshot freezeRule(WorkflowDefinitionSnapshot definitionSnapshot,
                                               WorkflowNodeDefinition node,
                                               boolean conditionResult) {
        if (definitionSnapshot == null || node == null
                || definitionSnapshot.definition().nodes().stream().noneMatch(node::equals)) {
            throw failure(Reason.SEMANTIC_VALIDATION,
                    "rule snapshot node must belong to the frozen workflow definition");
        }
        ObjectNode nodeDocument = nodeDefinitionDocument(definitionSnapshot.definition().versionReference(), node,
                definitionSnapshot.definition().conditionFields(), true);
        return new WorkflowNodeRuleSnapshot(definitionHash(definitionSnapshot),
                sha256(canonicalString(nodeDocument)), definitionSnapshot.definition().versionReference(),
                node, conditionResult);
    }

    public String writeRule(WorkflowNodeRuleSnapshot snapshot) {
        if (snapshot == null) {
            throw failure(Reason.STRUCTURE, "rule snapshot is required");
        }
        ObjectNode definition = nodeDefinitionDocument(snapshot.source(), snapshot.node(),
                Map.of(), false);
        String actualNodeHash = sha256(canonicalString(definition));
        if (!actualNodeHash.equals(snapshot.nodeDefinitionHash())) {
            throw failure(Reason.HASH_MISMATCH, "node definition hash does not match rule snapshot content");
        }
        ObjectNode root = definition.deepCopy();
        root.put("definitionHash", snapshot.definitionHash());
        root.put("nodeDefinitionHash", snapshot.nodeDefinitionHash());
        root.put("conditionResult", snapshot.conditionResult());
        return canonicalString(root);
    }

    public WorkflowNodeRuleSnapshot readRule(String json) {
        JsonNode root = readObject(json, "node rule snapshot");
        exactFields(root, RULE_FIELDS, "node rule snapshot");
        requireVersion(root);
        try {
            String definitionHash = requiredHash(root, "definitionHash");
            String storedNodeHash = requiredHash(root, "nodeDefinitionHash");
            WorkflowVersionReference source = readSource(requiredObject(root, "source"));
            WorkflowNodeReference reference = readNodeReference(requiredObject(root, "nodeReference"));
            requireMatchingReferenceKinds(source, reference);
            int sequenceNo = positiveInt(root, "sequenceNo");
            String nodeName = requiredText(root, "nodeName");
            ApprovalMode approvalMode = enumValue(root, "approvalMode", ApprovalMode.class);
            ApproverRuleDefinition approverRule = readApproverRule(requiredObject(root, "approverRule"));
            JsonNode conditionNode = requiredObject(root, "condition");
            ConditionRuleSource condition = conditionCodec.readStandaloneCondition(conditionNode);
            boolean conditionResult = requiredBoolean(root, "conditionResult");
            var node = new WorkflowNodeDefinition(reference, sequenceNo, nodeName, approvalMode,
                    approverRule, condition);
            validateStandaloneNode(source, node);
            ObjectNode definition = nodeDefinitionDocument(source, node, Map.of(), false);
            String actualNodeHash = sha256(canonicalString(definition));
            if (!storedNodeHash.equals(actualNodeHash)) {
                throw failure(Reason.HASH_MISMATCH, "nodeDefinitionHash does not match rule snapshot content");
            }
            return new WorkflowNodeRuleSnapshot(definitionHash, storedNodeHash, source, node, conditionResult);
        } catch (SnapshotCodecException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw failure(Reason.SEMANTIC_VALIDATION, "node rule snapshot has invalid business semantics", ex);
        }
    }

    private ObjectNode definitionDocument(WorkflowDefinitionSnapshot snapshot) {
        if (snapshot == null) {
            throw failure(Reason.STRUCTURE, "definition snapshot is required");
        }
        WorkflowPlanDefinition definition = snapshot.definition();
        try {
            definitionValidator.validate(definition);
        } catch (RuntimeException ex) {
            throw failure(Reason.SEMANTIC_VALIDATION, "workflow definition is invalid", ex);
        }
        ObjectNode root = object();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("businessType", definition.businessType().name());
        root.set("source", writeSource(definition.versionReference()));
        root.put("effectiveAt", snapshot.effectiveAt().toString());
        ArrayNode fields = array();
        definition.conditionFields().values().stream()
                .sorted(Comparator.comparing(ConditionFieldDefinition::fieldKey))
                .map(this::writeConditionField).forEach(fields::add);
        root.set("conditionFields", fields);
        ArrayNode nodes = array();
        for (WorkflowNodeDefinition node : definition.nodes()) {
            nodes.add(nodeDocument(node, definition.conditionFields()));
        }
        root.set("nodes", nodes);
        return root;
    }

    private ObjectNode nodeDefinitionDocument(WorkflowVersionReference source,
                                              WorkflowNodeDefinition node,
                                              Map<String, ConditionFieldDefinition> fields,
                                              boolean validateAgainstFields) {
        ObjectNode root = object();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.set("source", writeSource(source));
        ObjectNode nodePart = validateAgainstFields
                ? nodeDocument(node, fields) : standaloneNodeDocument(node);
        nodePart.fields().forEachRemaining(entry -> root.set(entry.getKey(), entry.getValue()));
        return root;
    }

    private ObjectNode standaloneNodeDocument(WorkflowNodeDefinition node) {
        ObjectNode value = object();
        value.set("nodeReference", writeNodeReference(node.reference()));
        value.put("sequenceNo", node.sequenceNo());
        value.put("nodeName", node.nodeName());
        value.put("approvalMode", node.approvalMode().name());
        value.set("approverRule", writeApproverRule(node.approverRule()));
        value.set("condition", conditionCodec.standaloneConditionDocument(node.conditionRule()));
        return value;
    }

    private ObjectNode nodeDocument(WorkflowNodeDefinition node, Map<String, ConditionFieldDefinition> fields) {
        if (node == null || fields == null) {
            throw failure(Reason.STRUCTURE, "node and condition fields are required");
        }
        ObjectNode value = object();
        value.set("nodeReference", writeNodeReference(node.reference()));
        value.put("sequenceNo", node.sequenceNo());
        value.put("nodeName", node.nodeName());
        value.put("approvalMode", node.approvalMode().name());
        value.set("approverRule", writeApproverRule(node.approverRule()));
        value.set("condition", conditionCodec.writeCondition(node.conditionRule(), fields));
        return value;
    }

    private ObjectNode writeSource(WorkflowVersionReference source) {
        ObjectNode value = object();
        switch (source) {
            case FixedWorkflowVersionReference fixed -> {
                value.put("type", "FIXED");
                value.put("fixedWorkflowVersionKey", fixed.versionKey());
            }
            case TemplateWorkflowVersionReference template -> {
                value.put("type", "TEMPLATE");
                value.put("templateId", template.templateId());
                value.put("templateVersionId", template.templateVersionId());
                value.put("versionNo", template.versionNo());
            }
        }
        return value;
    }

    private WorkflowVersionReference readSource(JsonNode value) {
        String type = requiredText(value, "type");
        return switch (type) {
            case "FIXED" -> {
                exactFields(value, FIXED_SOURCE_FIELDS, "FIXED source");
                yield new FixedWorkflowVersionReference(requiredText(value, "fixedWorkflowVersionKey"));
            }
            case "TEMPLATE" -> {
                exactFields(value, TEMPLATE_SOURCE_FIELDS, "TEMPLATE source");
                yield new TemplateWorkflowVersionReference(positiveLong(value, "templateId"),
                        positiveLong(value, "templateVersionId"), positiveInt(value, "versionNo"));
            }
            default -> throw failure(Reason.UNSUPPORTED_TYPE, "unknown workflow source type: " + type);
        };
    }

    private ObjectNode writeNodeReference(WorkflowNodeReference reference) {
        ObjectNode value = object();
        switch (reference) {
            case FixedWorkflowNodeReference fixed -> {
                value.put("type", "FIXED_NODE");
                value.put("nodeKey", fixed.nodeKey());
            }
            case TemplateWorkflowNodeReference template -> {
                value.put("type", "TEMPLATE_NODE");
                value.put("templateNodeId", template.templateNodeId());
            }
        }
        return value;
    }

    private WorkflowNodeReference readNodeReference(JsonNode value) {
        String type = requiredText(value, "type");
        return switch (type) {
            case "FIXED_NODE" -> {
                exactFields(value, FIXED_NODE_FIELDS, "FIXED_NODE reference");
                yield new FixedWorkflowNodeReference(requiredText(value, "nodeKey"));
            }
            case "TEMPLATE_NODE" -> {
                exactFields(value, TEMPLATE_NODE_FIELDS, "TEMPLATE_NODE reference");
                yield new TemplateWorkflowNodeReference(positiveLong(value, "templateNodeId"));
            }
            default -> throw failure(Reason.UNSUPPORTED_TYPE, "unknown node reference type: " + type);
        };
    }

    private ObjectNode writeApproverRule(ApproverRuleDefinition rule) {
        ObjectNode value = object();
        switch (rule) {
            case ApplicantDepartmentDutyRule applicant -> {
                value.put("type", "APPLICANT_DEPARTMENT_DUTY");
                value.put("dutyKey", applicant.dutyKey());
            }
            case FixedDepartmentDutyRule fixed -> {
                value.put("type", "FIXED_DEPARTMENT_DUTY");
                value.put("departmentCode", fixed.departmentCode());
                value.put("dutyKey", fixed.dutyKey());
            }
            case DirectUserRule direct -> {
                value.put("type", "DIRECT_USER");
                value.put("userId", direct.userId());
            }
            case DirectUsersRule direct -> {
                value.put("type", "DIRECT_USERS");
                ArrayNode ids = value.putArray("userIds");
                direct.userIds().forEach(ids::add);
            }
        }
        return value;
    }

    private ApproverRuleDefinition readApproverRule(JsonNode value) {
        String type = requiredText(value, "type");
        return switch (type) {
            case "APPLICANT_DEPARTMENT_DUTY" -> {
                exactFields(value, APPLICANT_DUTY_FIELDS, type + " rule");
                yield new ApplicantDepartmentDutyRule(requiredText(value, "dutyKey"));
            }
            case "FIXED_DEPARTMENT_DUTY" -> {
                exactFields(value, FIXED_DUTY_FIELDS, type + " rule");
                yield new FixedDepartmentDutyRule(requiredText(value, "departmentCode"),
                        requiredText(value, "dutyKey"));
            }
            case "DIRECT_USER" -> {
                exactFields(value, DIRECT_USER_FIELDS, type + " rule");
                yield new DirectUserRule(positiveLong(value, "userId"));
            }
            case "DIRECT_USERS" -> {
                exactFields(value, DIRECT_USERS_FIELDS, type + " rule");
                JsonNode ids = value.get("userIds");
                if (ids == null || !ids.isArray()) {
                    throw failure(Reason.STRUCTURE, "DIRECT_USERS userIds must be an array");
                }
                var userIds = new ArrayList<Long>();
                for (JsonNode id : ids) {
                    if (!id.isIntegralNumber() || !id.canConvertToLong() || id.longValue() <= 0) {
                        throw failure(Reason.STRUCTURE,
                                "DIRECT_USERS userIds must contain positive integers");
                    }
                    userIds.add(id.longValue());
                }
                try {
                    yield new DirectUsersRule(userIds);
                } catch (IllegalArgumentException exception) {
                    throw failure(Reason.SEMANTIC_VALIDATION, exception.getMessage());
                }
            }
            default -> throw failure(Reason.UNSUPPORTED_TYPE, "unknown approver rule type: " + type);
        };
    }

    private ObjectNode writeConditionField(ConditionFieldDefinition field) {
        ObjectNode value = object();
        value.put("fieldKey", field.fieldKey());
        value.put("dataType", field.dataType().name());
        value.put("required", field.required());
        return value;
    }

    private Map<String, ConditionFieldDefinition> readConditionFields(JsonNode values) {
        var result = new LinkedHashMap<String, ConditionFieldDefinition>();
        String previous = null;
        for (JsonNode value : values) {
            if (!value.isObject()) {
                throw failure(Reason.STRUCTURE, "condition field must be an object");
            }
            exactFields(value, CONDITION_FIELD_FIELDS, "condition field");
            String key = requiredText(value, "fieldKey");
            if (previous != null && previous.compareTo(key) >= 0) {
                throw failure(Reason.STRUCTURE, "condition fields must be uniquely sorted by fieldKey");
            }
            previous = key;
            var field = new ConditionFieldDefinition(key,
                    enumValue(value, "dataType", TemplateFieldType.class), requiredBoolean(value, "required"));
            result.put(key, field);
        }
        return Map.copyOf(result);
    }

    private List<WorkflowNodeDefinition> readNodes(JsonNode values,
                                                   Map<String, ConditionFieldDefinition> fields) {
        if (values.isEmpty()) {
            throw failure(Reason.STRUCTURE, "definition snapshot nodes must not be empty");
        }
        var result = new ArrayList<WorkflowNodeDefinition>(values.size());
        for (JsonNode value : values) {
            if (!value.isObject()) {
                throw failure(Reason.STRUCTURE, "workflow node must be an object");
            }
            exactFields(value, NODE_FIELDS, "workflow node");
            result.add(new WorkflowNodeDefinition(readNodeReference(requiredObject(value, "nodeReference")),
                    positiveInt(value, "sequenceNo"), requiredText(value, "nodeName"),
                    enumValue(value, "approvalMode", ApprovalMode.class),
                    readApproverRule(requiredObject(value, "approverRule")),
                    conditionCodec.readCondition(requiredObject(value, "condition"), fields)));
        }
        return List.copyOf(result);
    }


    private void validateStandaloneNode(WorkflowVersionReference source, WorkflowNodeDefinition node) {
        requireMatchingReferenceKinds(source, node.reference());
        if (source instanceof TemplateWorkflowVersionReference
                && node.approverRule() instanceof FixedDepartmentDutyRule) {
            throw failure(Reason.SEMANTIC_VALIDATION,
                    "template node cannot use a fixed department-duty rule");
        }
        if (node.sequenceNo() <= 0 || node.nodeName() == null || node.nodeName().isBlank()
                || node.nodeName().length() > 100 || node.approvalMode() == null
                || node.approverRule() == null || node.conditionRule() == null) {
            throw failure(Reason.SEMANTIC_VALIDATION, "node rule snapshot is incomplete");
        }
    }

    private void requireMatchingReferenceKinds(WorkflowVersionReference source,
                                               WorkflowNodeReference reference) {
        if ((source instanceof FixedWorkflowVersionReference)
                != (reference instanceof FixedWorkflowNodeReference)) {
            throw failure(Reason.SEMANTIC_VALIDATION,
                    "workflow source and node reference types do not match");
        }
    }

    private void requireVersion(JsonNode root) {
        JsonNode version = root.get("schemaVersion");
        if (version == null || !version.isIntegralNumber() || !version.canConvertToInt()
                || version.intValue() != SCHEMA_VERSION) {
            throw failure(Reason.SCHEMA_VERSION, "schemaVersion must be integer 1");
        }
    }

}
