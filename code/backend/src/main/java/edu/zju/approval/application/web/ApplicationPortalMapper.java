package edu.zju.approval.application.web;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import edu.zju.approval.application.draft.TransportMode;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import java.util.List;
import java.util.Optional;
import edu.zju.approval.application.draft.ReimbursementBudgetPolicy;
import edu.zju.approval.application.draft.ExpenseItem;
import edu.zju.approval.application.draft.ReimbursementReceipt;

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
    int insertTravelDetails(@Param("applicationId") long applicationId,
                            @Param("purpose") String purpose,
                            @Param("origin") String origin,
                            @Param("destination") String destination,
                            @Param("startAt") LocalDateTime startAt,
                            @Param("endAt") LocalDateTime endAt,
                            @Param("budgetMinor") long budgetMinor,
                            @Param("durationDays") int durationDays,
                            @Param("transportMode") TransportMode transportMode,
                            @Param("transportModeNote") String transportModeNote);
    int insertTravelCompanion(@Param("applicationId") long applicationId,
                              @Param("companion") TravelCompanionRow companion);
    Optional<TravelCompanionOption> findActiveTravelCompanion(@Param("userId") long userId);
    List<TravelCompanionOption> findTravelCompanionOptions(@Param("actorId") long actorId,
                                                            @Param("keyword") String keyword,
                                                            @Param("limit") int limit);
    int insertReimbursementDetails(@Param("applicationId") long applicationId,
                                   @Param("sourceApplicationId") Long sourceApplicationId,
                                   @Param("explanation") String explanation,
                                   @Param("budgetPolicy") ReimbursementBudgetPolicy budgetPolicy,
                                   @Param("overBudgetReason") String overBudgetReason);
    int updateReimbursementDetails(@Param("applicationId") long applicationId,
                                   @Param("sourceApplicationId") Long sourceApplicationId,
                                   @Param("explanation") String explanation,
                                   @Param("overBudgetReason") String overBudgetReason);
    int insertExpenseItem(@Param("applicationId") long applicationId,
                          @Param("expense") ExpenseItemRow expense);
    List<ReimbursementSourceOption> findEligibleReimbursementSources(@Param("applicantId") long applicantId);
    Optional<ReimbursementSourceOption> findEligibleReimbursementSource(@Param("applicantId") long applicantId,
                                                                         @Param("sourceId") long sourceId);
    Optional<edu.zju.approval.application.draft.ReimbursementDetails> findReimbursementDetail(
            @Param("applicationId") long applicationId);
    List<ExpenseItem> findExpenseItems(@Param("applicationId") long applicationId);
    List<ReimbursementReceipt> findReimbursementReceipts(@Param("applicationId") long applicationId);

    long countMine(@Param("applicantId") long applicantId,
                   @Param("status") ApplicationStatus status,
                   @Param("applicationType") ApplicationType applicationType,
                   @Param("keyword") String keyword,
                   @Param("submittedFrom") LocalDateTime submittedFrom,
                   @Param("submittedTo") LocalDateTime submittedTo);
    List<ApplicationSummary> findMine(@Param("applicantId") long applicantId,
                                      @Param("status") ApplicationStatus status,
                                      @Param("applicationType") ApplicationType applicationType,
                                      @Param("keyword") String keyword,
                                      @Param("submittedFrom") LocalDateTime submittedFrom,
                                      @Param("submittedTo") LocalDateTime submittedTo,
                                      @Param("limit") int limit, @Param("offset") long offset);
    long countCompleted(@Param("applicantId") long applicantId,
                        @Param("status") ApplicationStatus status,
                        @Param("applicationType") ApplicationType applicationType,
                        @Param("keyword") String keyword);
    List<ApplicationSummary> findCompleted(@Param("applicantId") long applicantId,
                                           @Param("status") ApplicationStatus status,
                                           @Param("applicationType") ApplicationType applicationType,
                                           @Param("keyword") String keyword,
                                           @Param("limit") int limit,
                                           @Param("offset") long offset);
    Optional<ApplicationDetailHeader> findDetailHeader(@Param("applicationId") long applicationId);
    boolean isParticipant(@Param("applicationId") long applicationId, @Param("userId") long userId);
    Optional<ProcurementDetailRow> findProcurementDetail(@Param("applicationId") long applicationId);
    List<ProcurementView.Item> findProcurementItems(@Param("applicationId") long applicationId);
    List<ProcurementView.Quote> findProcurementQuotes(@Param("applicationId") long applicationId);
    Optional<TravelDetailRow> findTravelDetail(@Param("applicationId") long applicationId);
    List<TravelView.Companion> findTravelCompanions(@Param("applicationId") long applicationId);
    List<CustomFieldRow> findCustomFields(@Param("applicationId") long applicationId);
    List<WorkflowProgressItem> findProgress(@Param("applicationId") long applicationId);
    List<ApprovalHistoryItem> findHistory(@Param("applicationId") long applicationId);

    List<PublishedTemplateHeaderRow> findPublishedTemplates(@Param("departmentId") long departmentId);
    List<PublishedTemplateView.Field> findPublishedTemplateFields(@Param("templateVersionId") long templateVersionId);
    Optional<PublishedTemplateHeaderRow> findPublishedTemplate(@Param("templateVersionId") long templateVersionId,
                                                               @Param("departmentId") long departmentId);
    List<PublishedTemplateView.Field> findTemplateFieldsForCreate(@Param("templateVersionId") long templateVersionId);

    int updateDraftHeader(@Param("id") long id, @Param("expectedVersion") int expectedVersion,
                          @Param("title") String title, @Param("remarks") String remarks,
                          @Param("totalAmountMinor") Long totalAmountMinor);
    int updateReimbursementDraftHeader(@Param("id") long id,
                                       @Param("expectedVersion") int expectedVersion,
                                       @Param("title") String title, @Param("remarks") String remarks,
                                       @Param("totalAmountMinor") Long totalAmountMinor,
                                       @Param("sourceApplicationId") Long sourceApplicationId);
    int updateProcurementDetails(@Param("applicationId") long applicationId,
                                 @Param("reason") String reason,
                                 @Param("expectedDate") LocalDate expectedDate,
                                 @Param("budgetMinor") long budgetMinor,
                                 @Param("singleSource") boolean singleSource,
                                 @Param("singleSourceReason") String singleSourceReason);
    int updateTravelDetails(@Param("applicationId") long applicationId,
                            @Param("purpose") String purpose,
                            @Param("origin") String origin,
                            @Param("destination") String destination,
                            @Param("startAt") LocalDateTime startAt,
                            @Param("endAt") LocalDateTime endAt,
                            @Param("budgetMinor") long budgetMinor,
                            @Param("durationDays") int durationDays,
                            @Param("transportMode") TransportMode transportMode,
                            @Param("transportModeNote") String transportModeNote);
    int clearChosenQuote(@Param("applicationId") long applicationId);
    int deleteProcurementItems(@Param("applicationId") long applicationId);
    int deleteProcurementQuotes(@Param("applicationId") long applicationId);
    int deleteProcurementDetails(@Param("applicationId") long applicationId);
    int deleteCustomFieldValues(@Param("applicationId") long applicationId);
    int deleteTravelCompanions(@Param("applicationId") long applicationId);
    int deleteTravelDetails(@Param("applicationId") long applicationId);
    int deleteReimbursementReceipts(@Param("applicationId") long applicationId);
    int deleteExpenseItems(@Param("applicationId") long applicationId);
    int deleteReimbursementDetails(@Param("applicationId") long applicationId);
    int deleteDraft(@Param("id") long id, @Param("expectedVersion") int expectedVersion);
    int copyTravelDetails(@Param("sourceId") long sourceId, @Param("targetId") long targetId);
    int copyTravelCompanions(@Param("sourceId") long sourceId, @Param("targetId") long targetId);
    int copyReimbursementDetails(@Param("sourceId") long sourceId, @Param("targetId") long targetId);
    int copyExpenseItems(@Param("sourceId") long sourceId, @Param("targetId") long targetId);
}
