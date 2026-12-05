package edu.zju.approval.application.draft;

import edu.zju.approval.application.domain.ApplicationStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Objects;

@Repository
@ConditionalOnProperty(
        name = "app.persistence.enabled",
        havingValue = "true",
        matchIfMissing = true)
@Transactional(readOnly = true)
public class MyBatisApplicationDraftRepository implements ApplicationDraftRepository {
    private final ApplicationDraftMapper mapper;

    public MyBatisApplicationDraftRepository(ApplicationDraftMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public ApplicationDraftAggregate getDraft(long applicationId) {
        var header = mapper.findApplication(applicationId)
                .orElseThrow(() -> new ApplicationDraftNotFoundException(applicationId));
        if (header.status() != ApplicationStatus.DRAFT) {
            throw new ApplicationIsNotDraftException(applicationId, header.status());
        }
        validateBusinessShape(header);

        var attachments = mapper.findAttachmentBindings(applicationId);
        DraftContent content = switch (header.applicationType()) {
            case PROCUREMENT -> new ProcurementDraft(
                    mapper.findProcurementDetails(applicationId)
                            .orElseThrow(() -> inconsistent(applicationId, "procurement details are missing")),
                    mapper.findProcurementItems(applicationId),
                    mapper.findProcurementQuotes(applicationId), attachments);
            case TRAVEL -> new TravelDraft(
                    mapper.findTravelDetails(applicationId)
                            .orElseThrow(() -> inconsistent(applicationId, "travel details are missing")),
                    mapper.findTravelCompanions(applicationId), attachments);
            case REIMBURSEMENT -> reimbursementDraft(header, attachments);
            case CUSTOM -> customDraft(header, attachments);
        };
        return new ApplicationDraftAggregate(header.toApplication(), content);
    }

    private ReimbursementDraft reimbursementDraft(
            ApplicationDraftHeader header, java.util.List<AttachmentBinding> attachments) {
        var details = mapper.findReimbursementDetails(header.id())
                .orElseThrow(() -> inconsistent(header.id(), "reimbursement details are missing"));
        if (!Objects.equals(header.sourceApplicationId(), details.sourceApplicationId())) {
            throw inconsistent(header.id(), "application and reimbursement source ids differ");
        }
        return new ReimbursementDraft(details, mapper.findExpenseItems(header.id()),
                mapper.findReimbursementReceipts(header.id()), attachments);
    }

    private CustomApplicationDraft customDraft(
            ApplicationDraftHeader header, java.util.List<AttachmentBinding> attachments) {
        if (header.templateVersionId() == null) {
            throw inconsistent(header.id(), "custom draft has no template version");
        }
        long versionId = header.templateVersionId();
        var version = mapper.findWorkflowTemplateVersion(versionId)
                .orElseThrow(() -> inconsistent(header.id(), "template version is missing"));
        var template = mapper.findWorkflowTemplateByVersionId(versionId)
                .orElseThrow(() -> inconsistent(header.id(), "template is missing"));
        if (template.id() != version.templateId()) {
            throw inconsistent(header.id(), "template version belongs to another template");
        }

        var fields = mapper.findTemplateFields(versionId);
        var fieldsById = new HashMap<Long, TemplateFieldDefinition>();
        for (var field : fields) {
            if (field.templateVersionId() != versionId || fieldsById.put(field.id(), field) != null) {
                throw inconsistent(header.id(), "template field set is inconsistent");
            }
        }

        var values = mapper.findApplicationFieldValues(header.id());
        var valueFieldIds = new java.util.HashSet<Long>();
        for (var value : values) {
            if (value.applicationId() != header.id()
                    || value.templateVersionId() != versionId
                    || !fieldsById.containsKey(value.templateFieldId())
                    || !valueFieldIds.add(value.templateFieldId())) {
                throw inconsistent(header.id(), "dynamic field value is outside the draft template");
            }
        }

        var fieldAttachments = mapper.findApplicationFieldAttachments(header.id());
        for (var attachment : fieldAttachments) {
            var field = fieldsById.get(attachment.templateFieldId());
            if (attachment.applicationId() != header.id()
                    || field == null
                    || field.dataType() != TemplateFieldType.ATTACHMENT
                    || !valueFieldIds.contains(field.id())) {
                throw inconsistent(header.id(), "dynamic attachment is outside its attachment field");
            }
        }

        return new CustomApplicationDraft(template, version,
                mapper.findTemplateVersionDepartments(versionId), fields, values,
                fieldAttachments, attachments);
    }

    private static void validateBusinessShape(ApplicationDraftHeader header) {
        int detailCount = (header.procurementDetailsPresent() ? 1 : 0)
                + (header.travelDetailsPresent() ? 1 : 0)
                + (header.reimbursementDetailsPresent() ? 1 : 0);
        boolean matches = switch (header.applicationType()) {
            case PROCUREMENT -> header.procurementDetailsPresent() && detailCount == 1;
            case TRAVEL -> header.travelDetailsPresent() && detailCount == 1;
            case REIMBURSEMENT -> header.reimbursementDetailsPresent() && detailCount == 1;
            case CUSTOM -> detailCount == 0;
        };
        if (!matches) {
            throw inconsistent(header.id(), "application type and business detail tables do not match");
        }
        if (header.applicationType() != edu.zju.approval.application.domain.ApplicationType.CUSTOM
                && header.templateVersionId() != null) {
            throw inconsistent(header.id(), "fixed application references a custom template");
        }
    }

    private static DraftDataIntegrityException inconsistent(long applicationId, String detail) {
        return new DraftDataIntegrityException(applicationId, detail);
    }
}
