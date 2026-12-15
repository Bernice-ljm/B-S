package edu.zju.approval.application.draft;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

/** Validates the bounded JSON constraints stored in template_fields.validation_rule. */
public final class TemplateFieldValidation {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> TEXT_RULES = Set.of("minLength", "maxLength");
    private static final Set<String> NUMBER_RULES = Set.of("min", "max");

    private TemplateFieldValidation() { }

    public static JsonNode parseRule(TemplateFieldType type, String raw) {
        if (type == null) throw new IllegalArgumentException("template field type is required");
        if (raw == null) {
            if (type == TemplateFieldType.SELECT) throw new IllegalArgumentException("SELECT fields require options");
            return null;
        }
        try {
            JsonNode rule = JSON.readTree(raw);
            if (rule == null || !rule.isObject()) throw new IllegalArgumentException("validation rule must be a JSON object");
            switch (type) {
                case TEXT, TEXTAREA -> validateTextRule(rule);
                case INTEGER, DECIMAL -> validateNumberRule(rule, type);
                case SELECT -> validateSelectRule(rule);
                case DATE, DATETIME, BOOLEAN, ATTACHMENT ->
                        throw new IllegalArgumentException("validation rules are not supported for " + type);
            }
            return rule;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("validation rule is malformed JSON", ex);
        }
    }

    public static void validateValue(TemplateFieldDefinition field, String value) {
        if (field == null || value == null || value.isBlank()) return;
        try {
            switch (field.dataType()) {
                case TEXT, TEXTAREA -> validateTextValue(field, value);
                case INTEGER -> validateNumericValue(field, new BigDecimal(value).stripTrailingZeros(), true);
                case DECIMAL -> validateNumericValue(field, new BigDecimal(value), false);
                case DATE -> LocalDate.parse(value);
                case DATETIME -> LocalDateTime.parse(value);
                case BOOLEAN -> {
                    if (!value.equals("true") && !value.equals("false")) throw new IllegalArgumentException("boolean must be true or false");
                }
                case SELECT -> validateSelectedValue(field, value);
                case ATTACHMENT -> throw new IllegalArgumentException("attachment fields do not accept text values");
            }
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("value does not match " + field.dataType() + " for field " + field.fieldKey(), ex);
        }
    }

    private static void validateTextRule(JsonNode rule) {
        exactFields(rule, TEXT_RULES);
        Integer min = optionalBound(rule, "minLength");
        Integer max = optionalBound(rule, "maxLength");
        if (min == null && max == null) throw new IllegalArgumentException("text rule requires minLength or maxLength");
        if (min != null && max != null && min > max) throw new IllegalArgumentException("minLength exceeds maxLength");
    }

    private static void validateNumberRule(JsonNode rule, TemplateFieldType type) {
        exactFields(rule, NUMBER_RULES);
        JsonNode min = rule.get("min"), max = rule.get("max");
        if (min == null && max == null) throw new IllegalArgumentException("numeric rule requires min or max");
        if ((min != null && !min.isNumber()) || (max != null && !max.isNumber()))
            throw new IllegalArgumentException("numeric bounds must be JSON numbers");
        if (type == TemplateFieldType.INTEGER
                && ((min != null && min.decimalValue().stripTrailingZeros().scale() > 0)
                || (max != null && max.decimalValue().stripTrailingZeros().scale() > 0)))
            throw new IllegalArgumentException("integer bounds must be whole numbers");
        if (min != null && max != null && min.decimalValue().compareTo(max.decimalValue()) > 0)
            throw new IllegalArgumentException("min exceeds max");
    }

    private static void validateSelectRule(JsonNode rule) {
        exactFields(rule, Set.of("options"));
        JsonNode options = rule.get("options");
        if (options == null || !options.isArray() || options.isEmpty()) throw new IllegalArgumentException("SELECT requires a non-empty options array");
        var seen = new HashSet<String>();
        for (JsonNode option : options) {
            if (!option.isTextual() || option.textValue().isBlank() || option.textValue().length() > 200
                    || !seen.add(option.textValue())) throw new IllegalArgumentException("SELECT options must be unique non-empty strings");
        }
    }

    private static void validateTextValue(TemplateFieldDefinition field, String value) {
        JsonNode rule = parseRule(field.dataType(), field.validationRule());
        int length = value.codePointCount(0, value.length());
        if (rule == null) return;
        Integer min = optionalBound(rule, "minLength"), max = optionalBound(rule, "maxLength");
        if (min != null && length < min || max != null && length > max) throw new IllegalArgumentException("text length is outside configured bounds");
    }

    private static void validateNumericValue(TemplateFieldDefinition field, BigDecimal value, boolean integer) {
        if (integer) value.toBigIntegerExact();
        JsonNode rule = parseRule(field.dataType(), field.validationRule());
        if (rule == null) return;
        JsonNode min = rule.get("min"), max = rule.get("max");
        if (min != null && value.compareTo(min.decimalValue()) < 0
                || max != null && value.compareTo(max.decimalValue()) > 0) throw new IllegalArgumentException("number is outside configured bounds");
    }

    private static void validateSelectedValue(TemplateFieldDefinition field, String value) {
        JsonNode rule = parseRule(field.dataType(), field.validationRule());
        boolean found = false;
        if (rule != null) for (JsonNode option : rule.get("options")) found |= option.textValue().equals(value);
        if (!found)
            throw new IllegalArgumentException("value is not one of the configured options");
    }

    private static Integer optionalBound(JsonNode object, String key) {
        JsonNode value = object.get(key);
        if (value == null) return null;
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0)
            throw new IllegalArgumentException(key + " must be a non-negative 32-bit integer");
        return value.intValue();
    }

    private static void exactFields(JsonNode object, Set<String> allowed) {
        var names = new HashSet<String>();
        object.fieldNames().forEachRemaining(names::add);
        if (!allowed.containsAll(names)) throw new IllegalArgumentException("unknown validation rule key");
    }
}
