package edu.zju.approval.application.draft;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TemplateFieldValidationTests {
    @Test
    void enforcesTextBoundsWithoutExecutingPatternsOrScripts() {
        var field = field(TemplateFieldType.TEXT, "{\"minLength\":2,\"maxLength\":4}");
        assertDoesNotThrow(() -> TemplateFieldValidation.validateValue(field, "审批"));
        assertThrows(IllegalArgumentException.class, () -> TemplateFieldValidation.validateValue(field, "A"));
    }

    @Test
    void validatesExactIntegerDecimalAndIsoDateValues() {
        assertDoesNotThrow(() -> TemplateFieldValidation.validateValue(field(TemplateFieldType.INTEGER,
                "{\"min\":1,\"max\":10}"), "10"));
        assertThrows(IllegalArgumentException.class, () -> TemplateFieldValidation.validateValue(
                field(TemplateFieldType.INTEGER, null), "1.5"));
        assertThrows(IllegalArgumentException.class, () -> TemplateFieldValidation.validateValue(
                field(TemplateFieldType.DECIMAL, "{\"min\":0,\"max\":99.99}"), "100"));
        assertThrows(IllegalArgumentException.class, () -> TemplateFieldValidation.validateValue(
                field(TemplateFieldType.DATE, null), "2026-02-30"));
    }

    @Test
    void restrictsSelectValuesToPublishedOptionsAndRejectsMalformedRules() {
        var field = field(TemplateFieldType.SELECT, "{\"options\":[\"采购\",\"报销\"]}");
        assertDoesNotThrow(() -> TemplateFieldValidation.validateValue(field, "采购"));
        assertThrows(IllegalArgumentException.class, () -> TemplateFieldValidation.validateValue(field, "差旅"));
        assertThrows(IllegalArgumentException.class,
                () -> TemplateFieldValidation.parseRule(TemplateFieldType.SELECT, "{}"));
    }

    private static TemplateFieldDefinition field(TemplateFieldType type, String rule) {
        return new TemplateFieldDefinition(1, 1, "value", "字段", type, false, rule, 1);
    }
}
