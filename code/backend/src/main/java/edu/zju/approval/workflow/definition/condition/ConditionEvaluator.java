package edu.zju.approval.workflow.definition.condition;

import static edu.zju.approval.workflow.definition.condition.ConditionRuleException.Reason;

public final class ConditionEvaluator {
    public boolean evaluate(ConditionExpression expression, ConditionEvaluationContext context) {
        if (expression == null) {
            throw new ConditionRuleException(Reason.AST_STRUCTURE, "condition expression is required");
        }
        if (context == null) {
            throw invalid("condition evaluation context is required");
        }
        ConditionExpressionValidator.validateAndCollect(expression, context.fieldDefinitions());
        return evaluateValidated(expression, context);
    }

    private boolean evaluateValidated(ConditionExpression expression,
                                      ConditionEvaluationContext context) {
        return switch (expression) {
            case ConditionExpression.Always ignored -> true;
            case ConditionExpression.AllOf all -> evaluateAll(all, context);
            case ConditionExpression.AnyOf any -> evaluateAny(any, context);
            case ConditionExpression.Comparison comparison -> evaluateComparison(comparison, context);
        };
    }

    private boolean evaluateAll(ConditionExpression.AllOf expression,
                                ConditionEvaluationContext context) {
        for (var child : expression.conditions()) {
            if (!evaluateValidated(child, context)) {
                return false;
            }
        }
        return true;
    }

    private boolean evaluateAny(ConditionExpression.AnyOf expression,
                                ConditionEvaluationContext context) {
        for (var child : expression.conditions()) {
            if (evaluateValidated(child, context)) {
                return true;
            }
        }
        return false;
    }

    private boolean evaluateComparison(ConditionExpression.Comparison comparison,
                                       ConditionEvaluationContext context) {
        ConditionValue actual = context.requireValue(comparison.field());
        ConditionValue expected = comparison.expectedValue();
        if (comparison.operator() == ComparisonOperator.IN) {
            if (!(expected instanceof ConditionValue.ValueList list)) {
                throw invalid("IN comparison requires a value list");
            }
            return list.values().stream().anyMatch(candidate -> equalValues(actual, candidate));
        }
        if (expected instanceof ConditionValue.ValueList) {
            throw invalid("only IN comparison accepts a value list");
        }
        if (actual.getClass() != expected.getClass()) {
            throw invalid("condition context type does not match comparison value type");
        }
        return switch (comparison.operator()) {
            case EQ -> equalValues(actual, expected);
            case NE -> !equalValues(actual, expected);
            case CONTAINS -> ((ConditionValue.StringValue) actual).value()
                    .contains(((ConditionValue.StringValue) expected).value());
            case GT -> compare(actual, expected) > 0;
            case GTE -> compare(actual, expected) >= 0;
            case LT -> compare(actual, expected) < 0;
            case LTE -> compare(actual, expected) <= 0;
            case IN -> throw new IllegalStateException("IN handled above");
        };
    }

    private static boolean equalValues(ConditionValue left, ConditionValue right) {
        if (left.getClass() != right.getClass()) {
            throw invalid("condition value types do not match");
        }
        return switch (left) {
            case ConditionValue.StringValue value -> value.value()
                    .equals(((ConditionValue.StringValue) right).value());
            case ConditionValue.IntegerValue value -> value.value()
                    == ((ConditionValue.IntegerValue) right).value();
            case ConditionValue.DecimalValue value -> value.value()
                    .compareTo(((ConditionValue.DecimalValue) right).value()) == 0;
            case ConditionValue.DateValue value -> value.value()
                    .equals(((ConditionValue.DateValue) right).value());
            case ConditionValue.DateTimeValue value -> value.value()
                    .equals(((ConditionValue.DateTimeValue) right).value());
            case ConditionValue.BooleanValue value -> value.value()
                    == ((ConditionValue.BooleanValue) right).value();
            case ConditionValue.ValueList ignored -> throw invalid("nested value lists are invalid");
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static int compare(ConditionValue left, ConditionValue right) {
        if (left.getClass() != right.getClass()) {
            throw invalid("condition value types do not match");
        }
        return switch (left) {
            case ConditionValue.IntegerValue value -> Long.compare(value.value(),
                    ((ConditionValue.IntegerValue) right).value());
            case ConditionValue.DecimalValue value -> value.value()
                    .compareTo(((ConditionValue.DecimalValue) right).value());
            case ConditionValue.DateValue value -> value.value()
                    .compareTo(((ConditionValue.DateValue) right).value());
            case ConditionValue.DateTimeValue value -> value.value()
                    .compareTo(((ConditionValue.DateTimeValue) right).value());
            default -> throw invalid("ordered comparison is not valid for this value type");
        };
    }

    private static ConditionRuleException invalid(String message) {
        return new ConditionRuleException(Reason.INVALID_CONTEXT, message);
    }
}
