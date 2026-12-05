package edu.zju.approval.application.draft;

import java.util.List;

public record CustomApplicationDraft(WorkflowTemplate template,
                                     WorkflowTemplateVersion version,
                                     List<WorkflowTemplateVersionDepartment> departments,
                                     List<TemplateFieldDefinition> fields,
                                     List<ApplicationFieldValue> values,
                                     List<ApplicationFieldAttachment> fieldAttachments,
                                     List<AttachmentBinding> attachments) implements DraftContent {
    public CustomApplicationDraft {
        departments = List.copyOf(departments);
        fields = List.copyOf(fields);
        values = List.copyOf(values);
        fieldAttachments = List.copyOf(fieldAttachments);
        attachments = List.copyOf(attachments);
    }
}
