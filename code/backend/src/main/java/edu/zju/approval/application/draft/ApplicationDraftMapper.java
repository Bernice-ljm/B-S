package edu.zju.approval.application.draft;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

@Mapper
public interface ApplicationDraftMapper {
    Optional<ApplicationDraftHeader> findApplication(@Param("applicationId") long applicationId);

    List<AttachmentBinding> findAttachmentBindings(@Param("applicationId") long applicationId);

    Optional<ProcurementDetails> findProcurementDetails(@Param("applicationId") long applicationId);

    List<ProcurementItem> findProcurementItems(@Param("applicationId") long applicationId);

    List<ProcurementQuote> findProcurementQuotes(@Param("applicationId") long applicationId);

    Optional<TravelDetails> findTravelDetails(@Param("applicationId") long applicationId);

    List<TravelCompanion> findTravelCompanions(@Param("applicationId") long applicationId);

    Optional<ReimbursementDetails> findReimbursementDetails(@Param("applicationId") long applicationId);

    List<ExpenseItem> findExpenseItems(@Param("applicationId") long applicationId);

    List<ReimbursementReceipt> findReimbursementReceipts(@Param("applicationId") long applicationId);

    Optional<WorkflowTemplate> findWorkflowTemplateByVersionId(
            @Param("templateVersionId") long templateVersionId);

    Optional<WorkflowTemplateVersion> findWorkflowTemplateVersion(
            @Param("templateVersionId") long templateVersionId);

    List<WorkflowTemplateVersionDepartment> findTemplateVersionDepartments(
            @Param("templateVersionId") long templateVersionId);

    List<TemplateFieldDefinition> findTemplateFields(
            @Param("templateVersionId") long templateVersionId);

    List<ApplicationFieldValue> findApplicationFieldValues(
            @Param("applicationId") long applicationId);

    List<ApplicationFieldAttachment> findApplicationFieldAttachments(
            @Param("applicationId") long applicationId);
}
