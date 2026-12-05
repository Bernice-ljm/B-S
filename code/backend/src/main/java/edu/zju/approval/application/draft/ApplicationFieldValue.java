package edu.zju.approval.application.draft;

public record ApplicationFieldValue(long id, long applicationId, long templateVersionId,
                                    long templateFieldId, String valueText) {
}
