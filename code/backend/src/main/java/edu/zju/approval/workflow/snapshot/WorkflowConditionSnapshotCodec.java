package edu.zju.approval.workflow.snapshot;

import static edu.zju.approval.workflow.snapshot.SnapshotCodecException.Reason;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.zju.approval.workflow.definition.AlwaysCondition;
import edu.zju.approval.workflow.definition.ConditionFieldDefinition;
import edu.zju.approval.workflow.definition.ConditionRuleSource;
import edu.zju.approval.workflow.definition.JsonConditionRuleSource;
import edu.zju.approval.workflow.definition.condition.ConditionExpression;
import edu.zju.approval.workflow.definition.condition.ConditionExpressionParser;
import edu.zju.approval.workflow.definition.condition.ConditionValue;
import java.util.Map;
import java.util.Set;

final class WorkflowConditionSnapshotCodec extends WorkflowSnapshotJsonSupport {

  private static final Set<String> CONDITION_DOCUMENT_FIELDS = Set.of(
    "schemaVersion",
    "root"
  );
  private static final Set<String> CONDITION_ALWAYS_FIELDS = Set.of("type");
  private static final Set<String> CONDITION_COMPOSITE_FIELDS = Set.of(
    "type",
    "conditions"
  );
  private static final Set<String> CONDITION_COMPARISON_FIELDS = Set.of(
    "type",
    "field",
    "operator",
    "value"
  );

  private final ConditionExpressionParser conditionParser;

  WorkflowConditionSnapshotCodec(ObjectMapper objectMapper) {
    super(objectMapper);
    this.conditionParser = new ConditionExpressionParser(this.objectMapper);
  }

  ObjectNode writeCondition(
    ConditionRuleSource source,
    Map<String, ConditionFieldDefinition> fields
  ) {
    ConditionExpression expression;
    try {
      expression = conditionParser.parse(source, fields);
    } catch (RuntimeException ex) {
      throw failure(
        Reason.SEMANTIC_VALIDATION,
        "condition rule cannot be snapshotted",
        ex
      );
    }
    ObjectNode document = object();
    document.put("schemaVersion", WorkflowSnapshotCodec.SCHEMA_VERSION);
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
        all
          .conditions()
          .stream()
          .map(this::writeConditionExpression)
          .forEach(conditions::add);
        value.set("conditions", conditions);
      }
      case ConditionExpression.AnyOf any -> {
        value.put("type", "ANY_OF");
        ArrayNode conditions = array();
        any
          .conditions()
          .stream()
          .map(this::writeConditionExpression)
          .forEach(conditions::add);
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
      case ConditionValue.StringValue item -> JsonNodeFactory.instance.textNode(
        item.value()
      );
      case ConditionValue.IntegerValue item -> JsonNodeFactory.instance.numberNode(
        item.value()
      );
      case ConditionValue.DecimalValue item -> JsonNodeFactory.instance.numberNode(
        item.value()
      );
      case ConditionValue.DateValue item -> JsonNodeFactory.instance.textNode(
        item.value().toString()
      );
      case ConditionValue.DateTimeValue item -> JsonNodeFactory.instance.textNode(
        item.value().toString()
      );
      case ConditionValue.BooleanValue item -> JsonNodeFactory.instance.booleanNode(
        item.value()
      );
      case ConditionValue.ValueList list -> {
        ArrayNode array = array();
        list
          .values()
          .stream()
          .map(this::writeConditionValue)
          .forEach(array::add);
        yield array;
      }
    };
  }

  ConditionRuleSource readCondition(
    JsonNode document,
    Map<String, ConditionFieldDefinition> fields
  ) {
    String canonical = canonicalString(document);
    ConditionExpression expression;
    try {
      expression = conditionParser.parse(
        new JsonConditionRuleSource(canonical),
        fields
      );
    } catch (RuntimeException ex) {
      throw failure(
        Reason.SEMANTIC_VALIDATION,
        "condition snapshot is invalid",
        ex
      );
    }
    return expression instanceof ConditionExpression.Always
      ? AlwaysCondition.INSTANCE
      : new JsonConditionRuleSource(canonical);
  }

  ConditionRuleSource readStandaloneCondition(JsonNode document) {
    validateStandaloneConditionDocument(document);
    return "ALWAYS".equals(document.path("root").path("type").asText())
      ? AlwaysCondition.INSTANCE
      : new JsonConditionRuleSource(canonicalString(document));
  }

  ObjectNode standaloneConditionDocument(ConditionRuleSource source) {
    if (source instanceof AlwaysCondition) {
      ObjectNode document = object();
      document.put("schemaVersion", WorkflowSnapshotCodec.SCHEMA_VERSION);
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
    validateStandaloneConditionNode(
      requiredObject(document, "root"),
      1,
      new Counter()
    );
  }

  private void validateStandaloneConditionNode(
    JsonNode node,
    int depth,
    Counter counter
  ) {
    if (
      depth > ConditionExpressionParser.MAX_DEPTH ||
      ++counter.nodes > ConditionExpressionParser.MAX_NODES
    ) {
      throw failure(
        Reason.SEMANTIC_VALIDATION,
        "condition complexity limit exceeded"
      );
    }
    String type = requiredText(node, "type");
    switch (type) {
      case "ALWAYS" -> exactFields(
        node,
        CONDITION_ALWAYS_FIELDS,
        "ALWAYS condition"
      );
      case "ALL_OF", "ANY_OF" -> {
        exactFields(node, CONDITION_COMPOSITE_FIELDS, type + " condition");
        JsonNode children = requiredArray(node, "conditions");
        if (children.isEmpty()) {
          throw failure(
            Reason.STRUCTURE,
            type + " conditions must not be empty"
          );
        }
        children.forEach(child ->
          validateStandaloneConditionNode(child, depth + 1, counter)
        );
      }
      case "COMPARISON" -> {
        exactFields(node, CONDITION_COMPARISON_FIELDS, "COMPARISON condition");
        requiredText(node, "field");
        enumValue(
          node,
          "operator",
          edu.zju.approval.workflow.definition.condition
            .ComparisonOperator.class
        );
        JsonNode value = node.get("value");
        if (
          value == null ||
          value.isNull() ||
          value.isObject() ||
          (value.isArray() && value.isEmpty())
        ) {
          throw failure(
            Reason.STRUCTURE,
            "comparison value has an invalid JSON shape"
          );
        }
        if (value.isArray()) {
          JsonNode first = value.get(0);
          value.forEach(item -> {
            if (
              item.isContainerNode() ||
              item.getNodeType() != first.getNodeType()
            ) {
              throw failure(
                Reason.STRUCTURE,
                "comparison value array must be flat and type-homogeneous"
              );
            }
          });
        }
      }
      default -> throw failure(
        Reason.UNSUPPORTED_TYPE,
        "unknown condition node type: " + type
      );
    }
  }

  private void requireVersion(JsonNode root) {
    JsonNode version = root.get("schemaVersion");
    if (
      version == null ||
      !version.isIntegralNumber() ||
      !version.canConvertToInt() ||
      version.intValue() != WorkflowSnapshotCodec.SCHEMA_VERSION
    ) {
      throw failure(Reason.SCHEMA_VERSION, "schemaVersion must be integer 1");
    }
  }
}
