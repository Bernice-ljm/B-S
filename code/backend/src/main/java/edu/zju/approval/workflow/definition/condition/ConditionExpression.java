package edu.zju.approval.workflow.definition.condition;

import edu.zju.approval.workflow.definition.ConditionFieldDefinition;

import java.util.List;
import java.util.Objects;

public sealed interface ConditionExpression permits ConditionExpression.Always,
        ConditionExpression.AllOf, ConditionExpression.AnyOf, ConditionExpression.Comparison {

    record Always() implements ConditionExpression {
        public static final Always INSTANCE = new Always();
    }

    record AllOf(List<ConditionExpression> conditions) implements ConditionExpression {
        public AllOf {
            conditions = immutableNonEmpty(conditions);
        }
    }

    record AnyOf(List<ConditionExpression> conditions) implements ConditionExpression {
        public AnyOf {
            conditions = immutableNonEmpty(conditions);
        }
    }

    record Comparison(ConditionFieldDefinition field, ComparisonOperator operator,
                      ConditionValue expectedValue) implements ConditionExpression {
        public Comparison {
            Objects.requireNonNull(field, "field");
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(expectedValue, "expectedValue");
        }
    }

    private static List<ConditionExpression> immutableNonEmpty(List<ConditionExpression> conditions) {
        Objects.requireNonNull(conditions, "conditions");
        var copy = List.copyOf(conditions);
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("composite condition must not be empty");
        }
        return copy;
    }
}
