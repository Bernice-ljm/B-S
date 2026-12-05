package edu.zju.approval.workflow.definition.condition;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

public sealed interface ConditionValue permits ConditionValue.StringValue,
        ConditionValue.IntegerValue, ConditionValue.DecimalValue, ConditionValue.DateValue,
        ConditionValue.DateTimeValue, ConditionValue.BooleanValue, ConditionValue.ValueList {

    record StringValue(String value) implements ConditionValue {
        public StringValue {
            Objects.requireNonNull(value, "value");
        }
    }

    record IntegerValue(long value) implements ConditionValue {
    }

    record DecimalValue(BigDecimal value) implements ConditionValue {
        public DecimalValue {
            Objects.requireNonNull(value, "value");
        }
    }

    record DateValue(LocalDate value) implements ConditionValue {
        public DateValue {
            Objects.requireNonNull(value, "value");
        }
    }

    record DateTimeValue(LocalDateTime value) implements ConditionValue {
        public DateTimeValue {
            Objects.requireNonNull(value, "value");
        }
    }

    record BooleanValue(boolean value) implements ConditionValue {
    }

    record ValueList(List<ConditionValue> values) implements ConditionValue {
        public ValueList {
            values = List.copyOf(values);
            if (values.isEmpty() || values.stream().anyMatch(ValueList.class::isInstance)) {
                throw new IllegalArgumentException("condition value list must be non-empty and flat");
            }
            Class<?> valueType = values.getFirst().getClass();
            if (values.stream().anyMatch(value -> value.getClass() != valueType)) {
                throw new IllegalArgumentException("condition value list must contain one value type");
            }
        }
    }
}
