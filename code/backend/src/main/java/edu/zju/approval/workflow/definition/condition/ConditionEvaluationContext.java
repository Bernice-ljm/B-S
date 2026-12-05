package edu.zju.approval.workflow.definition.condition;

import edu.zju.approval.application.draft.ApplicationFieldValue;
import edu.zju.approval.application.draft.CustomApplicationDraft;
import edu.zju.approval.application.draft.TemplateFieldDefinition;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.workflow.definition.ConditionFieldDefinition;
import edu.zju.approval.workflow.definition.TemplateWorkflowVersionReference;
import edu.zju.approval.workflow.definition.WorkflowPlanDefinition;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;

import static edu.zju.approval.workflow.definition.condition.ConditionRuleException.Reason;

public final class ConditionEvaluationContext {
    private final Map<String, ConditionFieldDefinition> fieldDefinitions;
    private final Map<String, ConditionValue> values;

    private ConditionEvaluationContext(Map<String, ConditionFieldDefinition> fieldDefinitions,
                                       Map<String, ConditionValue> values) {
        this.fieldDefinitions = Map.copyOf(fieldDefinitions);
        this.values = Map.copyOf(values);
    }

    public static ConditionEvaluationContext fromFieldValues(
            Map<String, ConditionFieldDefinition> fieldDefinitions,
            Map<String, String> rawValues, ConditionExpression expression) {
        if (rawValues == null) {
            throw failure(Reason.INVALID_CONTEXT, "raw condition values are required");
        }
        var referencedFields = ConditionExpressionValidator.validateAndCollect(expression, fieldDefinitions);
        for (String suppliedKey : rawValues.keySet()) {
            if (!fieldDefinitions.containsKey(suppliedKey)) {
                throw failure(Reason.UNKNOWN_FIELD, "value supplied for unknown field: " + suppliedKey);
            }
        }
        var converted = new HashMap<String, ConditionValue>();
        referencedFields.forEach(key -> {
            ConditionFieldDefinition definition = fieldDefinitions.get(key);
            if (!rawValues.containsKey(key) || rawValues.get(key) == null) {
                throw failure(Reason.MISSING_CONTEXT, "condition value is missing: " + key);
            }
            converted.put(key, convert(definition, rawValues.get(key)));
        });
        return new ConditionEvaluationContext(fieldDefinitions, converted);
    }

    public static ConditionEvaluationContext fromDraft(WorkflowPlanDefinition plan,
                                                        CustomApplicationDraft draft,
                                                        ConditionExpression expression) {
        if (plan == null || draft == null || draft.version() == null) {
            throw failure(Reason.INVALID_CONTEXT, "workflow plan and custom draft are required");
        }
        validateVersionBinding(plan, draft);
        var referencedFields = ConditionExpressionValidator.validateAndCollect(
                expression, plan.conditionFields());
        long versionId = draft.version().id();
        var fieldsById = new HashMap<Long, TemplateFieldDefinition>();
        var fieldsByKey = new HashMap<String, TemplateFieldDefinition>();
        for (var field : draft.fields()) {
            if (field.templateVersionId() != versionId
                    || fieldsById.put(field.id(), field) != null
                    || fieldsByKey.put(field.fieldKey(), field) != null) {
                throw failure(Reason.INVALID_CONTEXT, "draft field definitions are inconsistent");
            }
        }
        var valuesByFieldId = new HashMap<Long, ApplicationFieldValue>();
        Long applicationId = null;
        for (var value : draft.values()) {
            if (value.templateVersionId() != versionId || !fieldsById.containsKey(value.templateFieldId())
                    || valuesByFieldId.put(value.templateFieldId(), value) != null) {
                throw failure(Reason.INVALID_CONTEXT, "draft field values are inconsistent");
            }
            if (applicationId == null) {
                applicationId = value.applicationId();
            } else if (applicationId.longValue() != value.applicationId()) {
                throw failure(Reason.INVALID_CONTEXT, "draft values belong to different applications");
            }
        }

        var rawValues = new HashMap<String, String>();
        referencedFields.forEach(key -> {
            ConditionFieldDefinition conditionField = plan.conditionFields().get(key);
            var draftField = fieldsByKey.get(key);
            if (draftField == null || draftField.dataType() != conditionField.dataType()
                    || draftField.required() != conditionField.required()) {
                throw failure(Reason.INVALID_CONTEXT,
                        "workflow and draft field definitions differ: " + key);
            }
            var value = valuesByFieldId.get(draftField.id());
            if (value == null) {
                throw failure(Reason.MISSING_CONTEXT, "condition value is missing: " + key);
            }
            rawValues.put(key, value.valueText());
        });
        return fromFieldValues(plan.conditionFields(), rawValues, expression);
    }

    public ConditionValue requireValue(ConditionFieldDefinition field) {
        ConditionValue value = values.get(field.fieldKey());
        if (value == null) {
            throw failure(Reason.MISSING_CONTEXT,
                    "condition value is missing: " + field.fieldKey());
        }
        return value;
    }

    public Map<String, ConditionValue> values() {
        return values;
    }

    Map<String, ConditionFieldDefinition> fieldDefinitions() {
        return fieldDefinitions;
    }

    private static void validateVersionBinding(WorkflowPlanDefinition plan,
                                               CustomApplicationDraft draft) {
        if (!(plan.versionReference() instanceof TemplateWorkflowVersionReference reference)) {
            throw failure(Reason.INVALID_CONTEXT,
                    "custom draft requires a template workflow version reference");
        }
        if (draft.template() == null || draft.version().templateId() != draft.template().id()
                || reference.templateId() != draft.template().id()
                || reference.templateVersionId() != draft.version().id()
                || reference.versionNo() != draft.version().versionNo()) {
            throw failure(Reason.INVALID_CONTEXT,
                    "workflow plan and draft template versions do not match");
        }
    }

    private static ConditionValue convert(ConditionFieldDefinition field, String raw) {
        if (raw == null || raw.isBlank()) {
            throw conversion(field, "value is empty", null);
        }
        try {
            return switch (field.dataType()) {
                case TEXT, TEXTAREA -> new ConditionValue.StringValue(raw);
                case INTEGER -> {
                    requireUnpadded(raw, field);
                    yield new ConditionValue.IntegerValue(Long.parseLong(raw));
                }
                case DECIMAL -> {
                    requireUnpadded(raw, field);
                    yield new ConditionValue.DecimalValue(new BigDecimal(raw));
                }
                case DATE -> {
                    requireUnpadded(raw, field);
                    yield new ConditionValue.DateValue(LocalDate.parse(raw));
                }
                case DATETIME -> {
                    requireUnpadded(raw, field);
                    yield new ConditionValue.DateTimeValue(LocalDateTime.parse(raw));
                }
                case BOOLEAN -> {
                    if (!raw.equals("true") && !raw.equals("false")) {
                        throw conversion(field, "boolean must be exactly true or false", null);
                    }
                    yield new ConditionValue.BooleanValue(Boolean.parseBoolean(raw));
                }
                case SELECT, ATTACHMENT -> throw failure(Reason.UNSUPPORTED_FIELD_TYPE,
                        "field type is not supported for conditions: " + field.dataType());
            };
        } catch (ConditionRuleException ex) {
            throw ex;
        } catch (NumberFormatException | DateTimeParseException ex) {
            throw conversion(field, "value has invalid format or exceeds its supported range", ex);
        }
    }

    private static void requireUnpadded(String raw, ConditionFieldDefinition field) {
        if (!raw.equals(raw.trim())) {
            throw conversion(field, "value must not contain surrounding whitespace", null);
        }
    }

    private static ConditionRuleException conversion(ConditionFieldDefinition field,
                                                     String detail, Throwable cause) {
        return new ConditionRuleException(Reason.TYPE_CONVERSION,
                "invalid context value for field " + field.fieldKey() + ": " + detail, cause);
    }

    private static ConditionRuleException failure(Reason reason, String message) {
        return new ConditionRuleException(reason, message);
    }
}
