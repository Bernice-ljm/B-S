package edu.zju.approval.workflow.snapshot;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static edu.zju.approval.workflow.snapshot.SnapshotCodecException.Reason;

@Component
public final class WorkflowSnapshotCodec {
    public static final int SCHEMA_VERSION = 1;
    private static final int MAX_JSON_DEPTH = 64;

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
    private static final Set<String> CONDITION_DOCUMENT_FIELDS = Set.of("schemaVersion", "root");
    private static final Set<String> CONDITION_ALWAYS_FIELDS = Set.of("type");
    private static final Set<String> CONDITION_COMPOSITE_FIELDS = Set.of("type", "conditions");
    private static final Set<String> CONDITION_COMPARISON_FIELDS = Set.of("type", "field", "operator", "value");

    private final ObjectMapper objectMapper;
    private final WorkflowDefinitionValidator definitionValidator = new WorkflowDefinitionValidator();
    private final ConditionExpressionParser conditionParser;

    @SuppressWarnings("deprecation")
    public WorkflowSnapshotCodec(ObjectMapper objectMapper) {
        if (objectMapper == null) {
            throw new IllegalArgumentException("object mapper is required");
        }
        this.objectMapper = objectMapper.copy()
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        this.objectMapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(MAX_JSON_DEPTH)
                .build());
        this.conditionParser = new ConditionExpressionParser(this.objectMapper);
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
            ConditionRuleSource condition = readStandaloneCondition(conditionNode);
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
        value.set("condition", standaloneConditionDocument(node.conditionRule()));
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
        value.set("condition", writeCondition(node.conditionRule(), fields));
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
                    readCondition(requiredObject(value, "condition"), fields)));
        }
        return List.copyOf(result);
    }

    private ObjectNode writeCondition(ConditionRuleSource source,
                                      Map<String, ConditionFieldDefinition> fields) {
        ConditionExpression expression;
        try {
            expression = conditionParser.parse(source, fields);
        } catch (RuntimeException ex) {
            throw failure(Reason.SEMANTIC_VALIDATION, "condition rule cannot be snapshotted", ex);
        }
        ObjectNode document = object();
        document.put("schemaVersion", SCHEMA_VERSION);
        document.set("root", writeConditionExpression(expression));
        return document;
    }

    private ObjectNode writeConditionExpression(ConditionExpression expression) {
        ObjectNode value = object();
        switch (expression) {
            case ConditionExpression.Always ignored -> value.put("type", "ALWAYS");
            case ConditionExpression.AllOf all -> {
                value.put("type", "ALL_OF");
                ArrayNode conditions = array();
                all.conditions().stream().map(this::writeConditionExpression).forEach(conditions::add);
                value.set("conditions", conditions);
            }
            case ConditionExpression.AnyOf any -> {
                value.put("type", "ANY_OF");
                ArrayNode conditions = array();
                any.conditions().stream().map(this::writeConditionExpression).forEach(conditions::add);
                value.set("conditions", conditions);
            }
            case ConditionExpression.Comparison comparison -> {
                value.put("type", "COMPARISON");
                value.put("field", comparison.field().fieldKey());
                value.put("operator", comparison.operator().name());
                value.set("value", writeConditionValue(comparison.expectedValue()));
            }
        }
        return value;
    }

    private JsonNode writeConditionValue(ConditionValue value) {
        return switch (value) {
            case ConditionValue.StringValue item -> JsonNodeFactory.instance.textNode(item.value());
            case ConditionValue.IntegerValue item -> JsonNodeFactory.instance.numberNode(item.value());
            case ConditionValue.DecimalValue item -> JsonNodeFactory.instance.numberNode(item.value());
            case ConditionValue.DateValue item -> JsonNodeFactory.instance.textNode(item.value().toString());
            case ConditionValue.DateTimeValue item -> JsonNodeFactory.instance.textNode(item.value().toString());
            case ConditionValue.BooleanValue item -> JsonNodeFactory.instance.booleanNode(item.value());
            case ConditionValue.ValueList list -> {
                ArrayNode array = array();
                list.values().stream().map(this::writeConditionValue).forEach(array::add);
                yield array;
            }
        };
    }

    private ConditionRuleSource readCondition(JsonNode document,
                                              Map<String, ConditionFieldDefinition> fields) {
        String canonical = canonicalString(document);
        ConditionExpression expression;
        try {
            expression = conditionParser.parse(new JsonConditionRuleSource(canonical), fields);
        } catch (RuntimeException ex) {
            throw failure(Reason.SEMANTIC_VALIDATION, "condition snapshot is invalid", ex);
        }
        return expression instanceof ConditionExpression.Always
                ? AlwaysCondition.INSTANCE : new JsonConditionRuleSource(canonical);
    }

    private ConditionRuleSource readStandaloneCondition(JsonNode document) {
        validateStandaloneConditionDocument(document);
        return "ALWAYS".equals(document.path("root").path("type").asText())
                ? AlwaysCondition.INSTANCE
                : new JsonConditionRuleSource(canonicalString(document));
    }

    private ObjectNode standaloneConditionDocument(ConditionRuleSource source) {
        if (source instanceof AlwaysCondition) {
            ObjectNode document = object();
            document.put("schemaVersion", SCHEMA_VERSION);
            ObjectNode root = object();
            root.put("type", "ALWAYS");
            document.set("root", root);
            return document;
        }
        if (!(source instanceof JsonConditionRuleSource json)) {
            throw failure(Reason.UNSUPPORTED_TYPE, "unknown condition rule source");
        }
        JsonNode document = readObject(json.rawJson(), "condition");
        validateStandaloneConditionDocument(document);
        return (ObjectNode) canonicalize(document);
    }

    private void validateStandaloneConditionDocument(JsonNode document) {
        exactFields(document, CONDITION_DOCUMENT_FIELDS, "condition document");
        requireVersion(document);
        validateStandaloneConditionNode(requiredObject(document, "root"), 1, new Counter());
    }

    private void validateStandaloneConditionNode(JsonNode node, int depth, Counter counter) {
        if (depth > ConditionExpressionParser.MAX_DEPTH || ++counter.nodes > ConditionExpressionParser.MAX_NODES) {
            throw failure(Reason.SEMANTIC_VALIDATION, "condition complexity limit exceeded");
        }
        String type = requiredText(node, "type");
        switch (type) {
            case "ALWAYS" -> exactFields(node, CONDITION_ALWAYS_FIELDS, "ALWAYS condition");
            case "ALL_OF", "ANY_OF" -> {
                exactFields(node, CONDITION_COMPOSITE_FIELDS, type + " condition");
                JsonNode children = requiredArray(node, "conditions");
                if (children.isEmpty()) {
                    throw failure(Reason.STRUCTURE, type + " conditions must not be empty");
                }
                children.forEach(child -> validateStandaloneConditionNode(child, depth + 1, counter));
            }
            case "COMPARISON" -> {
                exactFields(node, CONDITION_COMPARISON_FIELDS, "COMPARISON condition");
                requiredText(node, "field");
                enumValue(node, "operator",
                        edu.zju.approval.workflow.definition.condition.ComparisonOperator.class);
                JsonNode value = node.get("value");
                if (value == null || value.isNull() || value.isObject()
                        || (value.isArray() && value.isEmpty())) {
                    throw failure(Reason.STRUCTURE, "comparison value has an invalid JSON shape");
                }
                if (value.isArray()) {
                    JsonNode first = value.get(0);
                    value.forEach(item -> {
                        if (item.isContainerNode() || item.getNodeType() != first.getNodeType()) {
                            throw failure(Reason.STRUCTURE,
                                    "comparison value array must be flat and type-homogeneous");
                        }
                    });
                }
            }
            default -> throw failure(Reason.UNSUPPORTED_TYPE, "unknown condition node type: " + type);
        }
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

    private JsonNode readObject(String json, String description) {
        if (json == null || json.isBlank()) {
            throw failure(Reason.JSON_FORMAT, description + " JSON is required");
        }
        try {
            JsonNode value = objectMapper.readTree(json);
            if (value == null || !value.isObject()) {
                throw failure(Reason.STRUCTURE, description + " must be a JSON object");
            }
            return value;
        } catch (SnapshotCodecException ex) {
            throw ex;
        } catch (Exception ex) {
            throw failure(Reason.JSON_FORMAT, description + " JSON is malformed", ex);
        }
    }

    private String canonicalString(JsonNode value) {
        try {
            return objectMapper.writeValueAsString(canonicalize(value));
        } catch (Exception ex) {
            throw failure(Reason.JSON_FORMAT, "snapshot cannot be serialized", ex);
        }
    }

    private JsonNode canonicalize(JsonNode value) {
        if (value.isObject()) {
            ObjectNode sorted = object();
            var names = new ArrayList<String>();
            value.fieldNames().forEachRemaining(names::add);
            names.sort(String::compareTo);
            names.forEach(name -> sorted.set(name, canonicalize(value.get(name))));
            return sorted;
        }
        if (value.isArray()) {
            ArrayNode array = array();
            value.forEach(item -> array.add(canonicalize(item)));
            return array;
        }
        if (value.isBigDecimal()) {
            BigDecimal decimal = value.decimalValue().stripTrailingZeros();
            return JsonNodeFactory.instance.numberNode(decimal.scale() < 0 ? decimal.setScale(0) : decimal);
        }
        return value;
    }

    private static String sha256(String canonicalJson) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonicalJson.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + java.util.HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private void requireVersion(JsonNode root) {
        JsonNode version = root.get("schemaVersion");
        if (version == null || !version.isIntegralNumber() || !version.canConvertToInt()
                || version.intValue() != SCHEMA_VERSION) {
            throw failure(Reason.SCHEMA_VERSION, "schemaVersion must be integer 1");
        }
    }

    private static void exactFields(JsonNode object, Set<String> expected, String description) {
        if (!object.isObject()) {
            throw failure(Reason.STRUCTURE, description + " must be an object");
        }
        var actual = new java.util.HashSet<String>();
        object.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(expected)) {
            throw failure(Reason.STRUCTURE,
                    description + " fields differ; expected " + expected + " but found " + actual);
        }
    }

    private static JsonNode requiredObject(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isObject()) {
            throw failure(Reason.STRUCTURE, field + " must be an object");
        }
        return value;
    }

    private static JsonNode requiredArray(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isArray()) {
            throw failure(Reason.STRUCTURE, field + " must be an array");
        }
        return value;
    }

    private static String requiredText(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw failure(Reason.STRUCTURE, field + " must be a non-blank string");
        }
        return value.textValue();
    }

    private static String requiredHash(JsonNode parent, String field) {
        String value = requiredText(parent, field);
        if (!value.matches("sha256:[0-9a-f]{64}")) {
            throw failure(Reason.STRUCTURE, field + " must be a sha256 hash");
        }
        return value;
    }

    private static boolean requiredBoolean(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isBoolean()) {
            throw failure(Reason.STRUCTURE, field + " must be a boolean");
        }
        return value.booleanValue();
    }

    private static long positiveLong(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
            throw failure(Reason.STRUCTURE, field + " must be a positive integer");
        }
        return value.longValue();
    }

    private static int positiveInt(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() <= 0) {
            throw failure(Reason.STRUCTURE, field + " must be a positive integer");
        }
        return value.intValue();
    }

    private static <E extends Enum<E>> E enumValue(JsonNode parent, String field, Class<E> type) {
        String value = requiredText(parent, field);
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ex) {
            throw failure(Reason.UNSUPPORTED_TYPE, "unknown " + field + ": " + value, ex);
        }
    }

    private static Instant canonicalInstant(String value) {
        try {
            Instant instant = Instant.parse(value);
            if (!instant.toString().equals(value)) {
                throw failure(Reason.STRUCTURE, "effectiveAt must use canonical UTC instant format");
            }
            return instant;
        } catch (SnapshotCodecException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw failure(Reason.STRUCTURE, "effectiveAt must be an ISO-8601 UTC instant", ex);
        }
    }

    private ObjectNode object() {
        return objectMapper.createObjectNode();
    }

    private ArrayNode array() {
        return objectMapper.createArrayNode();
    }

    private static SnapshotCodecException failure(Reason reason, String message) {
        return new SnapshotCodecException(reason, message);
    }

    private static SnapshotCodecException failure(Reason reason, String message, Throwable cause) {
        return new SnapshotCodecException(reason, message, cause);
    }

    private static final class Counter {
        private int nodes;
    }
}
