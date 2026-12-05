package edu.zju.approval.application.web;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Mapper
public interface ApplicationPortalMapper {
    int insertApplication(ApplicationCreateRow row);
    int insertProcurementDetails(@Param("applicationId") long applicationId,
                                 @Param("reason") String reason,
                                 @Param("expectedDate") LocalDate expectedDate,
                                 @Param("budgetMinor") long budgetMinor,
                                 @Param("singleSource") boolean singleSource,
                                 @Param("singleSourceReason") String singleSourceReason);
    int insertProcurementItem(@Param("applicationId") long applicationId,
                              @Param("item") ProcurementItemRow item);
    int insertProcurementQuote(@Param("applicationId") long applicationId,
                               @Param("quote") ProcurementQuoteRow quote);
    int setChosenQuote(@Param("applicationId") long applicationId, @Param("quoteId") long quoteId);
    int insertCustomFieldValue(@Param("applicationId") long applicationId,
                               @Param("templateVersionId") long templateVersionId,
                               @Param("fieldId") long fieldId, @Param("value") String value);

    long countMine(@Param("applicantId") long applicantId);
    List<ApplicationSummary> findMine(@Param("applicantId") long applicantId,
                                      @Param("limit") int limit, @Param("offset") long offset);
    Optional<ApplicationDetailHeader> findDetailHeader(@Param("applicationId") long applicationId);
    boolean isParticipant(@Param("applicationId") long applicationId, @Param("userId") long userId);
    Optional<ProcurementDetailRow> findProcurementDetail(@Param("applicationId") long applicationId);
    List<ProcurementView.Item> findProcurementItems(@Param("applicationId") long applicationId);
    List<ProcurementView.Quote> findProcurementQuotes(@Param("applicationId") long applicationId);
    List<CustomFieldRow> findCustomFields(@Param("applicationId") long applicationId);
    List<WorkflowProgressItem> findProgress(@Param("applicationId") long applicationId);
    List<ApprovalHistoryItem> findHistory(@Param("applicationId") long applicationId);

    List<PublishedTemplateHeaderRow> findPublishedTemplates(@Param("departmentId") long departmentId);
    List<PublishedTemplateView.Field> findPublishedTemplateFields(@Param("templateVersionId") long templateVersionId);
    Optional<PublishedTemplateHeaderRow> findPublishedTemplate(@Param("templateVersionId") long templateVersionId,
                                                               @Param("departmentId") long departmentId);
    List<PublishedTemplateView.Field> findTemplateFieldsForCreate(@Param("templateVersionId") long templateVersionId);
}
