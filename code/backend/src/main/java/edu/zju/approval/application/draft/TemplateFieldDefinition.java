package edu.zju.approval.application.draft;

public record TemplateFieldDefinition(long id, long templateVersionId, String fieldKey,
                                      String label, TemplateFieldType dataType,
                                      boolean required, String validationRule,
                                      int sequenceNo) {
}
