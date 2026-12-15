package edu.zju.approval.application.web;

import java.util.List;

public record PublishedTemplateView(long templateVersionId, String templateName, int versionNo,
                                    List<Field> fields) {
    public record Field(long id, String fieldKey, String label, String dataType,
                        boolean required, String validationRule, int sequenceNo) { }
}
