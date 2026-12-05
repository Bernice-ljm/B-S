package edu.zju.approval.workflow.definition;

import edu.zju.approval.application.draft.TemplateFieldType;

public record PublishedTemplateFieldRow(long id, long templateVersionId, String fieldKey,
                                        TemplateFieldType dataType, boolean required, int sequenceNo) {
}
