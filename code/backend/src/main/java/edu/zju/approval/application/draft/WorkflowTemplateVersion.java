package edu.zju.approval.application.draft;

import java.time.LocalDateTime;

public record WorkflowTemplateVersion(long id, long templateId, int versionNo,
                                      WorkflowTemplateStatus status,
                                      DepartmentScope departmentScope,
                                      LocalDateTime publishedAt, long createdBy,
                                      LocalDateTime createdAt) {
}
