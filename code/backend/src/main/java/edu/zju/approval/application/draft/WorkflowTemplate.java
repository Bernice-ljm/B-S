package edu.zju.approval.application.draft;

import java.time.LocalDateTime;

public record WorkflowTemplate(long id, String templateKey, String name, String description,
                               WorkflowTemplateStatus status, long createdBy,
                               LocalDateTime createdAt, LocalDateTime updatedAt) {
}
