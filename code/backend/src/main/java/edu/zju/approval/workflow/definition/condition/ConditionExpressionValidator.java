package edu.zju.approval.workflow.definition.condition;

import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.workflow.definition.ConditionFieldDefinition;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static edu.zju.approval.workflow.definition.condition.ConditionRuleException.Reason;

final class ConditionExpressionValidator {
    private ConditionExpressionValidator() {
    }

    static Set<String> validateAndCollect(ConditionExpression expression,
                                          Map<String, ConditionFieldDefinition> fields) {
        if (expression == null) {
            throw failure(Reason.AST_STRUCTURE, "condition expression is required");
        }
        validateFieldDefinitions(fields);
        var referencedFields = new HashSet<String>();
        validateNode(expression, fields, referencedFields, 1, new Counter());
        return Set.copyOf(referencedFields);
    }

    static void validateFieldDefinitions(Map<String, ConditionFieldDefinition> fields) {
        if (fields == null) {
            throw failure(Reason.AST_STRUCTURE, "condition field definitions are required");
        }
        fields.forEach((key, definition) -> {
            if (key == null || definition == null || !key.equals(definition.fieldKey())) {
                throw failure(Reason.AST_STRUCTURE, "condition field definition map is inconsistent");
            }
        });
    }

    static void validateOperator(ConditionFieldDefinition field, ComparisonOperator operator) {
        boolean allowed = switch (field.dataType()) {
            case TEXT, TEXTAREA -> operator == ComparisonOperator.EQ
                    || operator == ComparisonOperator.NE || operator == ComparisonOperator.CONTAINS;
            case INTEGER, DECIMAL -> operator == ComparisonOperator.EQ
                    || operator == ComparisonOperator.NE || operator == ComparisonOperator.GT
                    || operator == ComparisonOperator.GTE || operator == ComparisonOperator.LT
                    || operator == ComparisonOperator.LTE || operator == ComparisonOperator.IN;
            case DATE, DATETIME -> operator == ComparisonOperator.EQ
                    || operator == ComparisonOperator.NE || operator == ComparisonOperator.GT
                    || operator == ComparisonOperator.GTE || operator == ComparisonOperator.LT
                    || operator == ComparisonOperator.LTE;
            case BOOLEAN -> operator == ComparisonOperator.EQ || operator == ComparisonOperator.NE;
            case SELECT, ATTACHMENT -> throw failure(Reason.UNSUPPORTED_FIELD_TYPE,
                    "field type is not supported for conditions: " + field.dataType());
        };
        if (!allowed) {
            throw failure(Reason.INVALID_OPERATOR, operator + " is not allowed for " + field.dataType());
        }
    }

    private static void validateNode(ConditionExpression expression,
                                     Map<String, ConditionFieldDefinition> fields,
                                     Set<String> referencedFields, int depth, Counter counter) {
        if (depth > ConditionExpressionParser.MAX_DEPTH) {
            throw failure(Reason.COMPLEXITY_LIMIT,
                    "condition depth exceeds " + ConditionExpressionParser.MAX_DEPTH);
        }
        if (++counter.nodes > ConditionExpressionParser.MAX_NODES) {
            throw failure(Reason.COMPLEXITY_LIMIT,
                    "condition node count exceeds " + ConditionExpressionParser.MAX_NODES);
        }
        switch (expression) {
            case ConditionExpression.Always ignored -> {
            }
            case ConditionExpression.AllOf all -> all.conditions()
                    .forEach(child -> validateNode(child, fields, referencedFields, depth + 1, counter));
            case ConditionExpression.AnyOf any -> any.conditions()
                    .forEach(child -> validateNode(child, fields, referencedFields, depth + 1, counter));
            case ConditionExpression.Comparison comparison ->
                    validateComparison(comparison, fields, referencedFields);
        }
    }

    private static void validateComparison(ConditionExpression.Comparison comparison,
                                           Map<String, ConditionFieldDefinition> fields,
                                           Set<String> referencedFields) {
        ConditionFieldDefinition declared = fields.get(comparison.field().fieldKey());
        if (declared == null) {
            throw failure(Reason.UNKNOWN_FIELD,
                    "unknown condition field: " + comparison.field().fieldKey());
        }
        if (!declared.equals(comparison.field())) {
            throw failure(Reason.AST_STRUCTURE,
                    "comparison field definition does not match the workflow definition");
        }
        validateOperator(declared, comparison.operator());
        referencedFields.add(declared.fieldKey());

        if (comparison.operator() == ComparisonOperator.IN) {
            if (!(comparison.expectedValue() instanceof ConditionValue.ValueList list)) {
                throw failure(Reason.AST_STRUCTURE, "IN comparison requires a value list");
            }
            for (ConditionValue item : list.values()) {
                validateValueType(declared.dataType(), item);
            }
        } else {
            if (comparison.expectedValue() instanceof ConditionValue.ValueList) {
                throw failure(Reason.AST_STRUCTURE, "only IN comparison accepts a value list");
            }
            validateValueType(declared.dataType(), comparison.expectedValue());
        }
    }

    private static void validateValueType(TemplateFieldType fieldType, ConditionValue value) {
        boolean matches = switch (fieldType) {
            case TEXT, TEXTAREA -> value instanceof ConditionValue.StringValue;
            case INTEGER -> value instanceof ConditionValue.IntegerValue;
            case DECIMAL -> value instanceof ConditionValue.DecimalValue;
            case DATE -> value instanceof ConditionValue.DateValue;
            case DATETIME -> value instanceof ConditionValue.DateTimeValue;
            case BOOLEAN -> value instanceof ConditionValue.BooleanValue;
            case SELECT, ATTACHMENT -> false;
        };
        if (!matches) {
            throw failure(Reason.AST_STRUCTURE,
                    "comparison value type does not match field type " + fieldType);
        }
    }

    private static ConditionRuleException failure(Reason reason, String message) {
        return new ConditionRuleException(reason, message);
    }

    private static final class Counter {
        private int nodes;
    }
}
