package edu.zju.approval.workflow.definition.condition;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.workflow.definition.ConditionFieldDefinition;
import edu.zju.approval.workflow.definition.JsonConditionRuleSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static edu.zju.approval.workflow.definition.condition.ConditionRuleException.Reason;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConditionEvaluatorTests {
    private final ConditionExpressionParser parser = new ConditionExpressionParser(new ObjectMapper());
    private final ConditionEvaluator evaluator = new ConditionEvaluator();

    @Test
    void evaluatesAllAnyNestedAndAlwaysConditions() {
        var fields = Map.of(
                "count", field("count", TemplateFieldType.INTEGER),
                "enabled", field("enabled", TemplateFieldType.BOOLEAN));
        var expression = parse("""
                {"type":"ALL_OF","conditions":[
                  {"type":"ALWAYS"},
                  {"type":"COMPARISON","field":"count","operator":"GTE","value":10},
                  {"type":"ANY_OF","conditions":[
                    {"type":"COMPARISON","field":"enabled","operator":"EQ","value":false},
                    {"type":"COMPARISON","field":"count","operator":"LT","value":20}
                  ]}
                ]}
                """, fields);

        assertThat(evaluator.evaluate(expression,
                context(fields, Map.of("count", "15", "enabled", "true"), expression)))
                .isTrue();
        assertThat(evaluator.evaluate(expression,
                context(fields, Map.of("count", "21", "enabled", "true"), expression)))
                .isFalse();
    }

    @Test
    void evaluatesExactDecimalTemporalInAndCaseSensitiveContains() {
        assertComparison("decimal", TemplateFieldType.DECIMAL, "EQ", "1.00", "1.0", true);
        assertComparison("precise", TemplateFieldType.DECIMAL, "EQ",
                "12345678901234567890.123456789012345678901234567890",
                "12345678901234567890.123456789012345678901234567890", true);
        assertComparison("precise", TemplateFieldType.DECIMAL, "EQ",
                "12345678901234567890.123456789012345678901234567890",
                "12345678901234567890.123456789012345678901234567891", false);
        assertComparison("date", TemplateFieldType.DATE, "GT", "\"2026-11-29\"", "2026-11-30", true);
        assertComparison("datetime", TemplateFieldType.DATETIME, "LTE",
                "\"2026-11-30T12:00:00\"", "2026-11-30T12:00:00", true);
        assertComparison("integer", TemplateFieldType.INTEGER, "IN", "[1,3,5]", "3", true);
        assertComparison("text", TemplateFieldType.TEXT, "CONTAINS", "\"ZJU\"", "BS-ZJU-2026", true);
        assertComparison("text", TemplateFieldType.TEXT, "CONTAINS", "\"zju\"", "BS-ZJU-2026", false);
    }

    @Test
    void shortCircuitsRuntimeEvaluationButParserStillRejectsInvalidBranches() {
        var first = field("first", TemplateFieldType.INTEGER);
        var missing = field("missing", TemplateFieldType.INTEGER);
        var parserFields = Map.of("first", first, "missing", missing);
        var firstOnly = new ConditionExpression.Comparison(first, ComparisonOperator.EQ,
                new ConditionValue.IntegerValue(0));
        var context = context(parserFields, Map.of("first", "0", "missing", "invalid-but-unused"),
                firstOnly);

        var all = parse("""
                {"type":"ALL_OF","conditions":[
                  {"type":"COMPARISON","field":"first","operator":"GT","value":1},
                  {"type":"COMPARISON","field":"missing","operator":"EQ","value":1}
                ]}
                """, parserFields);
        assertThat(evaluator.evaluate(all, context)).isFalse();

        var any = parse("""
                {"type":"ANY_OF","conditions":[
                  {"type":"COMPARISON","field":"first","operator":"EQ","value":0},
                  {"type":"COMPARISON","field":"missing","operator":"EQ","value":1}
                ]}
                """, parserFields);
        assertThat(evaluator.evaluate(any, context)).isTrue();

        assertThatThrownBy(() -> parse("""
                {"type":"ANY_OF","conditions":[
                  {"type":"ALWAYS"},
                  {"type":"COMPARISON","field":"unknown","operator":"EQ","value":1}
                ]}
                """, parserFields))
                .isInstanceOf(ConditionRuleException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(Reason.UNKNOWN_FIELD);
    }

    @Test
    void reportsMissingContextInsteadOfReturningFalse() {
        var field = field("count", TemplateFieldType.INTEGER);
        var expression = parse("""
                {"type":"COMPARISON","field":"count","operator":"EQ","value":1}
                """, Map.of("count", field));
        assertThatThrownBy(() -> context(Map.of("count", field), Map.of(), expression))
                .isInstanceOf(ConditionRuleException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(Reason.MISSING_CONTEXT);
    }

    @Test
    void validatesHandBuiltAstBeforeEvaluationAndNeverLeaksClassCastException() {
        var integer = field("number", TemplateFieldType.INTEGER);
        var text = field("text", TemplateFieldType.TEXT);
        var fields = Map.of("number", integer, "text", text);
        var context = context(fields, Map.of(), ConditionExpression.Always.INSTANCE);

        assertRuleFailure(new ConditionExpression.Comparison(integer, ComparisonOperator.CONTAINS,
                new ConditionValue.IntegerValue(1)), context, Reason.INVALID_OPERATOR);
        assertRuleFailure(new ConditionExpression.Comparison(text, ComparisonOperator.EQ,
                new ConditionValue.IntegerValue(1)), context, Reason.AST_STRUCTURE);
        assertRuleFailure(new ConditionExpression.Comparison(integer, ComparisonOperator.IN,
                new ConditionValue.ValueList(List.of(new ConditionValue.StringValue("1")))),
                context, Reason.AST_STRUCTURE);
        assertRuleFailure(new ConditionExpression.Comparison(
                field("unknown", TemplateFieldType.INTEGER), ComparisonOperator.EQ,
                new ConditionValue.IntegerValue(1)), context, Reason.UNKNOWN_FIELD);
    }

    @Test
    void validatesHandBuiltAstComplexityBeforeShortCircuitEvaluation() {
        ConditionExpression deep = ConditionExpression.Always.INSTANCE;
        for (int i = 0; i < 16; i++) {
            deep = new ConditionExpression.AllOf(List.of(deep));
        }
        var tooWide = new ConditionExpression.AllOf(Collections.nCopies(128,
                ConditionExpression.Always.INSTANCE));
        var context = context(Map.of(), Map.of(), ConditionExpression.Always.INSTANCE);

        assertRuleFailure(deep, context, Reason.COMPLEXITY_LIMIT);
        assertRuleFailure(tooWide, context, Reason.COMPLEXITY_LIMIT);
    }

    @Test
    void rejectsNullInputsWithRuleExceptions() {
        var context = context(Map.of(), Map.of(), ConditionExpression.Always.INSTANCE);
        assertThatThrownBy(() -> evaluator.evaluate(null, context))
                .isInstanceOf(ConditionRuleException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(Reason.AST_STRUCTURE);
        assertThatThrownBy(() -> evaluator.evaluate(ConditionExpression.Always.INSTANCE, null))
                .isInstanceOf(ConditionRuleException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(Reason.INVALID_CONTEXT);
    }

    @Test
    void valueListDefensivelyCopiesAndDoesNotExposeMutableStorage() {
        var source = new ArrayList<ConditionValue>();
        source.add(new ConditionValue.DecimalValue(new BigDecimal("1.25")));
        var list = new ConditionValue.ValueList(source);
        source.add(new ConditionValue.DecimalValue(new BigDecimal("2.50")));

        assertThat(list.values()).containsExactly(
                new ConditionValue.DecimalValue(new BigDecimal("1.25")));
        assertThatThrownBy(() -> list.values().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private void assertComparison(String key, TemplateFieldType type, String operator,
                                  String literal, String actual, boolean expected) {
        var definition = field(key, type);
        var fields = Map.of(key, definition);
        var expression = parse("{\"type\":\"COMPARISON\",\"field\":\"" + key
                + "\",\"operator\":\"" + operator + "\",\"value\":" + literal + "}", fields);
        assertThat(evaluator.evaluate(expression, context(fields, Map.of(key, actual), expression)))
                .isEqualTo(expected);
    }

    private ConditionExpression parse(String root, Map<String, ConditionFieldDefinition> fields) {
        return parser.parse(new JsonConditionRuleSource(
                "{\"schemaVersion\":1,\"root\":" + root + "}"), fields);
    }

    private static ConditionEvaluationContext context(Map<String, ConditionFieldDefinition> fields,
                                                      Map<String, String> values,
                                                      ConditionExpression expression) {
        return ConditionEvaluationContext.fromFieldValues(fields, values, expression);
    }

    private void assertRuleFailure(ConditionExpression expression,
                                   ConditionEvaluationContext context, Reason reason) {
        assertThatThrownBy(() -> evaluator.evaluate(expression, context))
                .isInstanceOf(ConditionRuleException.class)
                .isNotInstanceOf(ClassCastException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(reason);
    }

    private static ConditionFieldDefinition field(String key, TemplateFieldType type) {
        return new ConditionFieldDefinition(key, type, true);
    }
}
