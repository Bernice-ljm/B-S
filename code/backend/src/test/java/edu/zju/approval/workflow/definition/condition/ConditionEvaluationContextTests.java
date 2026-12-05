package edu.zju.approval.workflow.definition.condition;

import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.application.draft.ApplicationFieldValue;
import edu.zju.approval.application.draft.CustomApplicationDraft;
import edu.zju.approval.application.draft.DepartmentScope;
import edu.zju.approval.application.draft.TemplateFieldDefinition;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.application.draft.WorkflowTemplate;
import edu.zju.approval.application.draft.WorkflowTemplateStatus;
import edu.zju.approval.application.draft.WorkflowTemplateVersion;
import edu.zju.approval.workflow.definition.ConditionFieldDefinition;
import edu.zju.approval.workflow.definition.TemplateWorkflowVersionReference;
import edu.zju.approval.workflow.definition.WorkflowPlanDefinition;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static edu.zju.approval.workflow.definition.condition.ConditionRuleException.Reason;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConditionEvaluationContextTests {
    @Test
    void convertsSupportedRawValuesWithoutInferringTypesFromInput() {
        var definitions = Map.of(
                "text", field("text", TemplateFieldType.TEXT),
                "integer", field("integer", TemplateFieldType.INTEGER),
                "decimal", field("decimal", TemplateFieldType.DECIMAL),
                "date", field("date", TemplateFieldType.DATE),
                "datetime", field("datetime", TemplateFieldType.DATETIME),
                "boolean", field("boolean", TemplateFieldType.BOOLEAN));
        var context = ConditionEvaluationContext.fromFieldValues(definitions, Map.of(
                "text", "ZJU",
                "integer", "9223372036854775807",
                "decimal", "10.2500",
                "date", "2026-11-30",
                "datetime", "2026-11-30T10:15:30",
                "boolean", "true"), allReferences(definitions));

        assertThat(context.values()).containsEntry("text", new ConditionValue.StringValue("ZJU"));
        assertThat(context.values()).containsEntry("integer",
                new ConditionValue.IntegerValue(Long.MAX_VALUE));
        assertThat(context.values()).containsEntry("decimal",
                new ConditionValue.DecimalValue(new BigDecimal("10.2500")));
        assertThat(context.values()).containsEntry("date",
                new ConditionValue.DateValue(LocalDate.of(2026, 11, 30)));
        assertThat(context.values()).containsEntry("datetime",
                new ConditionValue.DateTimeValue(LocalDateTime.of(2026, 11, 30, 10, 15, 30)));
        assertThat(context.values()).containsEntry("boolean", new ConditionValue.BooleanValue(true));
        assertThatThrownBy(() -> context.values().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsMissingExtraEmptyMalformedAndOverflowValuesByReason() {
        var number = field("n", TemplateFieldType.INTEGER);
        rejects(Map.of("n", number), Map.of(), reference(number), Reason.MISSING_CONTEXT);
        rejects(Map.of(), Map.of("extra", "1"), ConditionExpression.Always.INSTANCE,
                Reason.UNKNOWN_FIELD);
        rejectsOne(TemplateFieldType.TEXT, " ", Reason.TYPE_CONVERSION);
        rejectsOne(TemplateFieldType.INTEGER, "9223372036854775808", Reason.TYPE_CONVERSION);
        rejectsOne(TemplateFieldType.INTEGER, "1.0", Reason.TYPE_CONVERSION);
        rejectsOne(TemplateFieldType.DECIMAL, "NaN", Reason.TYPE_CONVERSION);
        rejectsOne(TemplateFieldType.BOOLEAN, "TRUE", Reason.TYPE_CONVERSION);
        rejectsOne(TemplateFieldType.DATE, "2026-02-30", Reason.TYPE_CONVERSION);
        rejectsOne(TemplateFieldType.DATETIME, "2026-11-30 10:15:30", Reason.TYPE_CONVERSION);
        rejectsOne(TemplateFieldType.SELECT, "A", Reason.UNSUPPORTED_FIELD_TYPE);
    }

    @Test
    void buildsContextFromExistingCustomDraftModelsAndRejectsDefinitionDrift() {
        var templateField = new TemplateFieldDefinition(30, 20, "amount", "Amount",
                TemplateFieldType.DECIMAL, true, null, 1);
        var conditionField = field("amount", TemplateFieldType.DECIMAL);
        var plan = new WorkflowPlanDefinition(new TemplateWorkflowVersionReference(10, 20, 1),
                ApplicationType.CUSTOM, List.of(), Map.of("amount", conditionField));
        var draft = draft(List.of(templateField),
                List.of(new ApplicationFieldValue(40, 50, 20, 30, "12.50")));

        var expression = reference(conditionField);
        var context = ConditionEvaluationContext.fromDraft(plan, draft, expression);
        assertThat(context.requireValue(conditionField))
                .isEqualTo(new ConditionValue.DecimalValue(new BigDecimal("12.50")));

        var drifted = new TemplateFieldDefinition(30, 20, "amount", "Amount",
                TemplateFieldType.INTEGER, true, null, 1);
        assertThatThrownBy(() -> ConditionEvaluationContext.fromDraft(plan,
                draft(List.of(drifted), List.of(new ApplicationFieldValue(40, 50, 20, 30, "12"))),
                expression))
                .isInstanceOf(ConditionRuleException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(Reason.INVALID_CONTEXT);

        assertThatThrownBy(() -> ConditionEvaluationContext.fromDraft(plan,
                draft(List.of(templateField), List.of(
                        new ApplicationFieldValue(40, 50, 20, 30, "12.50"),
                        new ApplicationFieldValue(41, 50, 20, 30, "13.50"))), expression))
                .isInstanceOf(ConditionRuleException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(Reason.INVALID_CONTEXT);
    }

    @Test
    void convertsOnlyReferencedFieldsAndLeavesUnsupportedSelectUntouched() {
        var amount = field("amount", TemplateFieldType.DECIMAL);
        var choice = field("choice", TemplateFieldType.SELECT);
        var unusedInteger = field("unusedInteger", TemplateFieldType.INTEGER);
        var definitions = Map.of("amount", amount, "choice", choice,
                "unusedInteger", unusedInteger);
        var amountComparison = new ConditionExpression.Comparison(amount, ComparisonOperator.EQ,
                new ConditionValue.DecimalValue(new BigDecimal("12.50")));
        var nested = new ConditionExpression.AllOf(List.of(
                ConditionExpression.Always.INSTANCE,
                new ConditionExpression.AnyOf(List.of(amountComparison))));

        var context = ConditionEvaluationContext.fromFieldValues(definitions,
                Map.of("amount", "12.50", "choice", "not-a-validated-option",
                        "unusedInteger", "not-an-integer"), nested);

        assertThat(context.values()).containsOnlyKeys("amount");
        assertThat(new ConditionEvaluator().evaluate(nested, context)).isTrue();
        assertThatThrownBy(() -> ConditionEvaluationContext.fromFieldValues(definitions,
                Map.of("amount", "invalid-but-unused", "choice", "A",
                        "unusedInteger", "also-invalid"), reference(choice)))
                .isInstanceOf(ConditionRuleException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(Reason.UNSUPPORTED_FIELD_TYPE);
    }

    @Test
    void rejectsEveryTemplateVersionMismatchEvenWhenFieldsAreIdentical() {
        var templateField = new TemplateFieldDefinition(30, 20, "amount", "Amount",
                TemplateFieldType.DECIMAL, true, null, 1);
        var conditionField = field("amount", TemplateFieldType.DECIMAL);
        var expression = reference(conditionField);
        var draft = draft(List.of(templateField),
                List.of(new ApplicationFieldValue(40, 50, 20, 30, "12.50")));

        rejectsVersion(new TemplateWorkflowVersionReference(11, 20, 1), conditionField, draft, expression);
        rejectsVersion(new TemplateWorkflowVersionReference(10, 21, 1), conditionField, draft, expression);
        rejectsVersion(new TemplateWorkflowVersionReference(10, 20, 2), conditionField, draft, expression);
    }

    private static CustomApplicationDraft draft(List<TemplateFieldDefinition> fields,
                                                List<ApplicationFieldValue> values) {
        LocalDateTime now = LocalDateTime.of(2026, 11, 30, 12, 0);
        return new CustomApplicationDraft(
                new WorkflowTemplate(10, "T", "Template", null, WorkflowTemplateStatus.PUBLISHED,
                        1, now, now),
                new WorkflowTemplateVersion(20, 10, 1, WorkflowTemplateStatus.PUBLISHED,
                        DepartmentScope.ALL_DEPARTMENTS, now, 1, now),
                List.of(), fields, values, List.of(), List.of());
    }

    private static void rejectsOne(TemplateFieldType type, String raw, Reason reason) {
        var definition = field("field", type);
        rejects(Map.of("field", definition), Map.of("field", raw), reference(definition), reason);
    }

    private static void rejects(Map<String, ConditionFieldDefinition> definitions,
                                Map<String, String> values, ConditionExpression expression, Reason reason) {
        assertThatThrownBy(() -> ConditionEvaluationContext.fromFieldValues(definitions, values, expression))
                .isInstanceOf(ConditionRuleException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(reason);
    }

    private static void rejectsVersion(TemplateWorkflowVersionReference reference,
                                       ConditionFieldDefinition field, CustomApplicationDraft draft,
                                       ConditionExpression expression) {
        var plan = new WorkflowPlanDefinition(reference, ApplicationType.CUSTOM,
                List.of(), Map.of(field.fieldKey(), field));
        assertThatThrownBy(() -> ConditionEvaluationContext.fromDraft(plan, draft, expression))
                .isInstanceOf(ConditionRuleException.class)
                .extracting(ex -> ((ConditionRuleException) ex).reason())
                .isEqualTo(Reason.INVALID_CONTEXT);
    }

    private static ConditionExpression allReferences(
            Map<String, ConditionFieldDefinition> definitions) {
        return new ConditionExpression.AllOf(definitions.values().stream()
                .map(ConditionEvaluationContextTests::reference)
                .map(ConditionExpression.class::cast)
                .toList());
    }

    private static ConditionExpression.Comparison reference(ConditionFieldDefinition field) {
        ConditionValue value = switch (field.dataType()) {
            case TEXT, TEXTAREA, SELECT -> new ConditionValue.StringValue("expected");
            case INTEGER -> new ConditionValue.IntegerValue(0);
            case DECIMAL -> new ConditionValue.DecimalValue(BigDecimal.ZERO);
            case DATE -> new ConditionValue.DateValue(LocalDate.of(2026, 1, 1));
            case DATETIME -> new ConditionValue.DateTimeValue(LocalDateTime.of(2026, 1, 1, 0, 0));
            case BOOLEAN -> new ConditionValue.BooleanValue(false);
            case ATTACHMENT -> throw new IllegalArgumentException("attachment cannot be a condition field");
        };
        return new ConditionExpression.Comparison(field, ComparisonOperator.EQ, value);
    }

    private static ConditionFieldDefinition field(String key, TemplateFieldType type) {
        return new ConditionFieldDefinition(key, type, true);
    }
}
