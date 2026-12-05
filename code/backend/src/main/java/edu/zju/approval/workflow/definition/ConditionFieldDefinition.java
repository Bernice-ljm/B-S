package edu.zju.approval.workflow.definition;

import edu.zju.approval.application.draft.TemplateFieldType;

public record ConditionFieldDefinition(String fieldKey, TemplateFieldType dataType, boolean required) {
    public ConditionFieldDefinition {
        if (fieldKey == null || fieldKey.isBlank() || fieldKey.length() > 64 || dataType == null) {
            throw new IllegalArgumentException("condition field definition is invalid");
        }
        if (!required || dataType == TemplateFieldType.ATTACHMENT) {
            throw new IllegalArgumentException("only required, comparable fields may be condition fields");
        }
    }
}
