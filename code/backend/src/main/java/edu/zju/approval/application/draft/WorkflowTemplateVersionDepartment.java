package edu.zju.approval.application.draft;

public record WorkflowTemplateVersionDepartment(long templateVersionId, long departmentId,
                                                DepartmentScope scopeType) {
}
