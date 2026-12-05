package edu.zju.approval.workflow.definition.condition;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.workflow.definition.AlwaysCondition;
import edu.zju.approval.workflow.definition.ConditionFieldDefinition;
import edu.zju.approval.workflow.definition.ConditionRuleSource;
import edu.zju.approval.workflow.definition.JsonConditionRuleSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;

import static edu.zju.approval.workflow.definition.condition.ConditionRuleException.Reason;

public final class ConditionExpressionParser {
    public static final int MAX_DEPTH = 16;
    public static final int MAX_NODES = 128;
    // Allow one business-depth overflow to reach the domain complexity check while still
    // rejecting arbitrarily deep JSON during stream parsing.
    public static final int MAX_JSON_NESTING_DEPTH = MAX_DEPTH * 2 + 3;

    private static final Set<String> DOCUMENT_FIELDS = Set.of("schemaVersion", "root");
    private static final Set<String> ALWAYS_FIELDS = Set.of("type");
    private static final Set<String> COMPOSITE_FIELDS = Set.of("type", "conditions");
    private static final Set<String> COMPARISON_FIELDS = Set.of("type", "field", "operator", "value");

    private final ObjectMapper objectMapper;

    @SuppressWarnings("deprecation")
    public ConditionExpressionParser(ObjectMapper objectMapper) {
        if (objectMapper == null) {
            throw new IllegalArgumentException("object mapper is required");
        }
        this.objectMapper = objectMapper.copy()
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        this.objectMapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(MAX_JSON_NESTING_DEPTH)
                .build());
    }

    public ConditionExpression parse(ConditionRuleSource source,
                                     Map<String, ConditionFieldDefinition> fields) {
        if (source == null || fields == null) {
            throw failure(Reason.AST_STRUCTURE, "condition source and field definitions are required");
        }
        ConditionExpressionValidator.validateFieldDefinitions(fields);
        if (source instanceof AlwaysCondition) {
            return ConditionExpression.Always.INSTANCE;
        }
        if (!(source instanceof JsonConditionRuleSource jsonSource)) {
            throw failure(Reason.AST_STRUCTURE, "unknown condition rule source");
        }
        try {
            JsonNode document = objectMapper.readTree(jsonSource.rawJson());
            if (document == null || !document.isObject()) {
                throw failure(Reason.AST_STRUCTURE, "condition document must be a JSON object");
            }
            exactFields(document, DOCUMENT_FIELDS, "condition document");
            JsonNode version = document.get("schemaVersion");
            if (version == null || !version.isIntegralNumber() || !version.canConvertToInt()
                    || version.intValue() != 1) {
                throw failure(Reason.SCHEMA_VERSION, "schemaVersion must be integer 1");
            }
            JsonNode root = document.get("root");
            if (root == null) {
                throw failure(Reason.AST_STRUCTURE, "root condition is required");
            }
            return parseNode(root, fields, 1, new Counter());
        } catch (ConditionRuleException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ConditionRuleException(Reason.JSON_FORMAT, "condition JSON is malformed", ex);
        }
    }

    private ConditionExpression parseNode(JsonNode node, Map<String, ConditionFieldDefinition> fields,
                                          int depth, Counter counter) {
        if (depth > MAX_DEPTH) {
            throw failure(Reason.COMPLEXITY_LIMIT, "condition depth exceeds " + MAX_DEPTH);
        }
        if (++counter.nodes > MAX_NODES) {
            throw failure(Reason.COMPLEXITY_LIMIT, "condition node count exceeds " + MAX_NODES);
        }
        if (!node.isObject()) {
            throw failure(Reason.AST_STRUCTURE, "condition node must be a JSON object");
        }
        JsonNode typeNode = node.get("type");
        if (typeNode == null || !typeNode.isTextual()) {
            throw failure(Reason.AST_STRUCTURE, "condition node type must be a string");
        }
        return switch (typeNode.textValue()) {
            case "ALWAYS" -> {
                exactFields(node, ALWAYS_FIELDS, "ALWAYS");
                yield ConditionExpression.Always.INSTANCE;
            }
            case "ALL_OF" -> parseComposite(node, fields, depth, counter, true);
            case "ANY_OF" -> parseComposite(node, fields, depth, counter, false);
            case "COMPARISON" -> parseComparison(node, fields);
            default -> throw failure(Reason.AST_STRUCTURE,
                    "unknown condition node type: " + typeNode.textValue());
        };
    }

    private ConditionExpression parseComposite(JsonNode node,
                                               Map<String, ConditionFieldDefinition> fields,
                                               int depth, Counter counter, boolean all) {
        exactFields(node, COMPOSITE_FIELDS, all ? "ALL_OF" : "ANY_OF");
        JsonNode children = node.get("conditions");
        if (children == null || !children.isArray() || children.isEmpty()) {
            throw failure(Reason.AST_STRUCTURE, "composite conditions must be a non-empty array");
        }
        var parsed = new ArrayList<ConditionExpression>(children.size());
        for (JsonNode child : children) {
            parsed.add(parseNode(child, fields, depth + 1, counter));
        }
        return all ? new ConditionExpression.AllOf(parsed) : new ConditionExpression.AnyOf(parsed);
    }

    private ConditionExpression parseComparison(JsonNode node,
                                                Map<String, ConditionFieldDefinition> fields) {
        exactFields(node, COMPARISON_FIELDS, "COMPARISON");
        JsonNode fieldNode = node.get("field");
        JsonNode operatorNode = node.get("operator");
        if (fieldNode == null || !fieldNode.isTextual() || fieldNode.textValue().isBlank()) {
            throw failure(Reason.AST_STRUCTURE, "comparison field must be a non-blank string");
        }
        if (operatorNode == null || !operatorNode.isTextual()) {
            throw failure(Reason.AST_STRUCTURE, "comparison operator must be a string");
        }
        ConditionFieldDefinition field = fields.get(fieldNode.textValue());
        if (field == null) {
            throw failure(Reason.UNKNOWN_FIELD, "unknown condition field: " + fieldNode.textValue());
        }
        ComparisonOperator operator;
        try {
            operator = ComparisonOperator.valueOf(operatorNode.textValue());
        } catch (IllegalArgumentException ex) {
            throw failure(Reason.INVALID_OPERATOR, "unknown comparison operator: " + operatorNode.textValue());
        }
        ConditionExpressionValidator.validateOperator(field, operator);
        JsonNode valueNode = node.get("value");
        if (valueNode == null) {
            throw failure(Reason.AST_STRUCTURE, "comparison value is required");
        }
        ConditionValue expected = operator == ComparisonOperator.IN
                ? parseList(valueNode, field) : parseScalar(valueNode, field);
        return new ConditionExpression.Comparison(field, operator, expected);
    }

    private static ConditionValue parseList(JsonNode node, ConditionFieldDefinition field) {
        if (!node.isArray() || node.isEmpty()) {
            throw failure(Reason.AST_STRUCTURE, "IN value must be a non-empty array");
        }
        var values = new ArrayList<ConditionValue>(node.size());
        for (JsonNode item : node) {
            values.add(parseScalar(item, field));
        }
        return new ConditionValue.ValueList(values);
    }

    private static ConditionValue parseScalar(JsonNode node, ConditionFieldDefinition field) {
        try {
            return switch (field.dataType()) {
                case TEXT, TEXTAREA -> {
                    if (!node.isTextual()) {
                        throw conversion(field, "value must be a string", null);
                    }
                    yield new ConditionValue.StringValue(node.textValue());
                }
                case INTEGER -> {
                    if (!node.isIntegralNumber() || !node.canConvertToLong()) {
                        throw conversion(field, "value must be a 64-bit integer", null);
                    }
                    yield new ConditionValue.IntegerValue(node.longValue());
                }
                case DECIMAL -> {
                    if (!node.isNumber()) {
                        throw conversion(field, "value must be a JSON number", null);
                    }
                    yield new ConditionValue.DecimalValue(node.decimalValue());
                }
                case DATE -> {
                    if (!node.isTextual()) {
                        throw conversion(field, "value must be an ISO date string", null);
                    }
                    yield new ConditionValue.DateValue(LocalDate.parse(node.textValue()));
                }
                case DATETIME -> {
                    if (!node.isTextual()) {
                        throw conversion(field, "value must be an ISO date-time string", null);
                    }
                    yield new ConditionValue.DateTimeValue(LocalDateTime.parse(node.textValue()));
                }
                case BOOLEAN -> {
                    if (!node.isBoolean()) {
                        throw conversion(field, "value must be a boolean", null);
                    }
                    yield new ConditionValue.BooleanValue(node.booleanValue());
                }
                case SELECT, ATTACHMENT -> throw failure(Reason.UNSUPPORTED_FIELD_TYPE,
                        "field type is not supported for conditions: " + field.dataType());
            };
        } catch (ConditionRuleException ex) {
            throw ex;
        } catch (DateTimeParseException | ArithmeticException ex) {
            throw conversion(field, "comparison value has invalid format", ex);
        }
    }

    private static void exactFields(JsonNode object, Set<String> allowed, String description) {
        object.fieldNames().forEachRemaining(name -> {
            if (!allowed.contains(name)) {
                throw failure(Reason.AST_STRUCTURE, "unknown " + description + " field: " + name);
            }
        });
        if (object.size() != allowed.size()) {
            throw failure(Reason.AST_STRUCTURE, description + " has missing fields");
        }
    }

    private static ConditionRuleException conversion(ConditionFieldDefinition field,
                                                     String detail, Throwable cause) {
        return new ConditionRuleException(Reason.TYPE_CONVERSION,
                "invalid value for field " + field.fieldKey() + ": " + detail, cause);
    }

    private static ConditionRuleException failure(Reason reason, String message) {
        return new ConditionRuleException(reason, message);
    }

    private static final class Counter {
        private int nodes;
    }
}
