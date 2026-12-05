package edu.zju.approval.workflow.definition;

import edu.zju.approval.application.draft.DepartmentScope;
import edu.zju.approval.application.draft.WorkflowTemplateStatus;

import java.time.LocalDateTime;

public record PublishedTemplateHeader(long templateId, String templateKey, String templateName,
                                      WorkflowTemplateStatus templateStatus,
                                      long templateVersionId, int versionNo,
                                      WorkflowTemplateStatus versionStatus,
                                      DepartmentScope departmentScope,
                                      LocalDateTime publishedAt) {
}
