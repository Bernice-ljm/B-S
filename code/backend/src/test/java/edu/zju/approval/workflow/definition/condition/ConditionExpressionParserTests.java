package edu.zju.approval.workflow.definition.condition;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.workflow.definition.AlwaysCondition;
import edu.zju.approval.workflow.definition.ConditionFieldDefinition;
import edu.zju.approval.workflow.definition.JsonConditionRuleSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static edu.zju.approval.workflow.definition.condition.ConditionRuleException.Reason;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConditionExpressionParserTests {
    private final ConditionExpressionParser parser = new ConditionExpressionParser(new ObjectMapper());

    @Test
    void parsesAlwaysAllOfAnyOfAndComparisonAsImmutableAst() {
        assertThat(parser.parse(AlwaysCondition.INSTANCE, Map.of()))
                .isInstanceOf(ConditionExpression.Always.class);
        assertThat(parse("""
                {"schemaVersion":1,"root":{"type":"ALWAYS"}}
                """, Map.of())).isInstanceOf(ConditionExpression.Always.class);

        var all = (ConditionExpression.AllOf) parse("""
                {"schemaVersion":1,"root":{"type":"ALL_OF","conditions":[
                  {"type":"ALWAYS"},
                  {"type":"COMPARISON","field":"name","operator":"CONTAINS","value":"ZJU"}
                ]}}
                """, fields(field("name", TemplateFieldType.TEXT)));
        assertThat(all.conditions()).hasSize(2);
        assertThatThrownBy(() -> all.conditions().clear())
                .isInstanceOf(UnsupportedOperationException.class);

        var any = parse("""
                {"schemaVersion":1,"root":{"type":"ANY_OF","conditions":[
                  {"type":"ALWAYS"},{"type":"ALWAYS"}
                ]}}
                """, Map.of());
        assertThat(any).isInstanceOf(ConditionExpression.AnyOf.class);
    }

    @Test
    void rejectsVersionMalformedDuplicateUnknownMissingAndWronglyTypedProperties() {
        rejects("{\"schemaVersion\":2,\"root\":{\"type\":\"ALWAYS\"}}", Map.of(), Reason.SCHEMA_VERSION);
        rejects("{\"schemaVersion\":1.0,\"root\":{\"type\":\"ALWAYS\"}}", Map.of(), Reason.SCHEMA_VERSION);
        rejects("{", Map.of(), Reason.JSON_FORMAT);
        rejects("{\"schemaVersion\":1,\"schemaVersion\":1,\"root\":{\"type\":\"ALWAYS\"}}",
                Map.of(), Reason.JSON_FORMAT);
        rejects("{\"schemaVersion\":1,\"root\":{\"type\":\"ALWAYS\",\"extra\":1}}",
                Map.of(), Reason.AST_STRUCTURE);
        rejects("{\"schemaVersion\":1}", Map.of(), Reason.AST_STRUCTURE);
        rejects("{\"schemaVersion\":1,\"root\":[]}", Map.of(), Reason.AST_STRUCTURE);
        rejects("{\"schemaVersion\":1,\"root\":{\"type\":\"UNKNOWN\"}}",
                Map.of(), Reason.AST_STRUCTURE);
        rejects("{\"schemaVersion\":1,\"root\":{\"type\":1}}",
                Map.of(), Reason.AST_STRUCTURE);
        rejects("{\"schemaVersion\":1,\"root\":{\"type\":\"ALWAYS\",\"type\":\"ALWAYS\"}}",
                Map.of(), Reason.JSON_FORMAT);
        rejects(document("{\"type\":\"ALL_OF\"}"), Map.of(), Reason.AST_STRUCTURE);
        rejects(document("{\"type\":\"ANY_OF\",\"conditions\":[{\"type\":\"ALWAYS\"}],\"extra\":1}"),
                Map.of(), Reason.AST_STRUCTURE);
        rejects(document("{\"type\":\"COMPARISON\",\"field\":\"name\",\"operator\":\"EQ\"}"),
                fields(field("name", TemplateFieldType.TEXT)), Reason.AST_STRUCTURE);
    }

    @Test
    void rejectsEmptyCompositeUnknownFieldOperatorAndInvalidInArray() {
        rejects(document("{\"type\":\"ALL_OF\",\"conditions\":[]}"), Map.of(), Reason.AST_STRUCTURE);
        rejects(document(comparison("missing", "EQ", "1")), Map.of(), Reason.UNKNOWN_FIELD);
        rejects(document(comparison("count", "CONTAINS", "1")),
                fields(field("count", TemplateFieldType.INTEGER)), Reason.INVALID_OPERATOR);
        rejects(document(comparison("count", "UNKNOWN", "1")),
                fields(field("count", TemplateFieldType.INTEGER)), Reason.INVALID_OPERATOR);
        rejects(document(comparison("count", "IN", "[]")),
                fields(field("count", TemplateFieldType.INTEGER)), Reason.AST_STRUCTURE);
        rejects(document(comparison("count", "IN", "[1,\"2\"]")),
                fields(field("count", TemplateFieldType.INTEGER)), Reason.TYPE_CONVERSION);
    }

    @Test
    void enforcesEverySupportedTypeOperatorMatrixAndStrictLiteralTypes() {
        accepts("text", TemplateFieldType.TEXT, "EQ", "\"a\"");
        accepts("area", TemplateFieldType.TEXTAREA, "CONTAINS", "\"a\"");
        accepts("integer", TemplateFieldType.INTEGER, "IN", "[1,2]");
        accepts("decimal", TemplateFieldType.DECIMAL, "GTE", "1.20");
        accepts("date", TemplateFieldType.DATE, "LT", "\"2026-12-01\"");
        accepts("datetime", TemplateFieldType.DATETIME, "GT", "\"2026-12-01T10:15:30\"");
        accepts("boolean", TemplateFieldType.BOOLEAN, "NE", "false");

        rejects(document(comparison("text", "GT", "\"a\"")),
                fields(field("text", TemplateFieldType.TEXT)), Reason.INVALID_OPERATOR);
        rejects(document(comparison("date", "IN", "[\"2026-12-01\"]")),
                fields(field("date", TemplateFieldType.DATE)), Reason.INVALID_OPERATOR);
        rejects(document(comparison("boolean", "GT", "true")),
                fields(field("boolean", TemplateFieldType.BOOLEAN)), Reason.INVALID_OPERATOR);
        rejects(document(comparison("integer", "EQ", "1.5")),
                fields(field("integer", TemplateFieldType.INTEGER)), Reason.TYPE_CONVERSION);
        rejects(document(comparison("integer", "EQ", "9223372036854775808")),
                fields(field("integer", TemplateFieldType.INTEGER)), Reason.TYPE_CONVERSION);
        rejects(document(comparison("date", "EQ", "\"2026-02-30\"")),
                fields(field("date", TemplateFieldType.DATE)), Reason.TYPE_CONVERSION);
        rejects(document(comparison("boolean", "EQ", "\"true\"")),
                fields(field("boolean", TemplateFieldType.BOOLEAN)), Reason.TYPE_CONVERSION);
    }

    @Test
    void rejectsSelectWithoutTrustedOptionsAndAttachmentAtDefinitionBoundary() {
        rejects(document(comparison("choice", "EQ", "\"A\"")),
                fields(field("choice", TemplateFieldType.SELECT)), Reason.UNSUPPORTED_FIELD_TYPE);
        assertThatThrownBy(() -> field("attachment", TemplateFieldType.ATTACHMENT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("comparable");
    }

    @Test
    void rejectsAnIllegalOperatorForEveryActualFieldType() {
        rejectsOperator(TemplateFieldType.TEXT, "GT", "\"a\"");
        rejectsOperator(TemplateFieldType.TEXTAREA, "LTE", "\"a\"");
        rejectsOperator(TemplateFieldType.INTEGER, "CONTAINS", "1");
        rejectsOperator(TemplateFieldType.DECIMAL, "CONTAINS", "1.25");
        rejectsOperator(TemplateFieldType.DATE, "IN", "[\"2026-11-30\"]");
        rejectsOperator(TemplateFieldType.DATETIME, "IN", "[\"2026-11-30T10:00:00\"]");
        rejectsOperator(TemplateFieldType.BOOLEAN, "LT", "true");
        rejects(document(comparison("field", "EQ", "\"A\"")),
                fields(field("field", TemplateFieldType.SELECT)), Reason.UNSUPPORTED_FIELD_TYPE);
    }

    @Test
    void acceptsDepthAndNodeCountBoundariesAndRejectsOverflow() {
        assertThat(parse(document(nestedAll(15)), Map.of())).isNotNull();
        rejects(document(nestedAll(16)), Map.of(), Reason.COMPLEXITY_LIMIT);

        assertThat(parse(document(wideAll(127)), Map.of())).isNotNull();
        rejects(document(wideAll(128)), Map.of(), Reason.COMPLEXITY_LIMIT);
    }

    @Test
    void validatesEntireTreeEvenWhenRuntimeCouldShortCircuit() {
        String root = """
                {"type":"ANY_OF","conditions":[
                  {"type":"ALWAYS"},
                  {"type":"COMPARISON","field":"missing","operator":"EQ","value":1}
                ]}
                """;
        rejects(document(root), Map.of(), Reason.UNKNOWN_FIELD);
    }

    @Test
    void preservesExactHighPrecisionDecimalScalarsAndInElements() {
        var decimal = field("amount", TemplateFieldType.DECIMAL);
        var scalar = (ConditionExpression.Comparison) parse(document(comparison("amount", "EQ",
                "12345678901234567890.123456789012345678901234567890")), fields(decimal));
        var scalarValue = (ConditionValue.DecimalValue) scalar.expectedValue();
        assertThat(scalarValue.value()).isEqualByComparingTo(
                new BigDecimal("12345678901234567890.123456789012345678901234567890"));

        var in = (ConditionExpression.Comparison) parse(document(comparison("amount", "IN",
                "[0.000000000000000000000000000001,1.2,999999999999999999999999999999.999999999]")),
                fields(decimal));
        var values = ((ConditionValue.ValueList) in.expectedValue()).values().stream()
                .map(ConditionValue.DecimalValue.class::cast)
                .map(ConditionValue.DecimalValue::value)
                .toList();
        assertThat(values).usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(
                        new BigDecimal("0.000000000000000000000000000001"),
                        new BigDecimal("1.2"),
                        new BigDecimal("999999999999999999999999999999.999999999"));
    }

    @Test
    void rejectsFieldMapAliasesAndStreamLevelExcessiveNesting() {
        var definition = field("actual", TemplateFieldType.TEXT);
        rejects(document("{\"type\":\"ALWAYS\"}"), Map.of("alias", definition),
                Reason.AST_STRUCTURE);

        String deeplyNestedValue = "0";
        for (int i = 0; i < ConditionExpressionParser.MAX_JSON_NESTING_DEPTH + 1; i++) {
            deeplyNestedValue = "[" + deeplyNestedValue + "]";
        }
        String json = document("{\"type\":\"COMPARISON\",\"field\":\"amount\","
                + "\"operator\":\"EQ\",\"value\":" + deeplyNestedValue + "}");
        rejects(json, fields(field("amount", TemplateFieldType.DECIMAL)), Reason.JSON_FORMAT);
    }

    private void accepts(String key, TemplateFieldType type, String operator, String value) {
        var result = parse(document(comparison(key, operator, value)), fields(field(key, type)));
        assertThat(result).isInstanceOf(ConditionExpression.Comparison.class);
    }

    private void rejectsOperator(TemplateFieldType type, String operator, String value) {
        rejects(document(comparison("field", operator, value)), fields(field("field", type)),
                Reason.INVALID_OPERATOR);
    }

    private ConditionExpression parse(String json, Map<String, ConditionFieldDefinition> fields) {
        return parser.parse(new JsonConditionRuleSource(json), fields);
    }

    private void rejects(String json, Map<String, ConditionFieldDefinition> fields, Reason reason) {
        assertThatThrownBy(() -> parse(json, fields))
                .isInstanceOf(ConditionRuleException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(reason);
    }

    private static String document(String root) {
        return "{\"schemaVersion\":1,\"root\":" + root + "}";
    }

    private static String comparison(String field, String operator, String value) {
        return "{\"type\":\"COMPARISON\",\"field\":\"" + field
                + "\",\"operator\":\"" + operator + "\",\"value\":" + value + "}";
    }

    private static String nestedAll(int wrapperCount) {
        String node = "{\"type\":\"ALWAYS\"}";
        for (int i = 0; i < wrapperCount; i++) {
            node = "{\"type\":\"ALL_OF\",\"conditions\":[" + node + "]}";
        }
        return node;
    }

    private static String wideAll(int childCount) {
        return "{\"type\":\"ALL_OF\",\"conditions\":["
                + String.join(",", java.util.Collections.nCopies(childCount,
                "{\"type\":\"ALWAYS\"}")) + "]}";
    }

    private static ConditionFieldDefinition field(String key, TemplateFieldType type) {
        return new ConditionFieldDefinition(key, type, true);
    }

    private static Map<String, ConditionFieldDefinition> fields(ConditionFieldDefinition field) {
        return Map.of(field.fieldKey(), field);
    }
}
