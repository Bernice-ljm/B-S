package edu.zju.approval.attachment;

import edu.zju.approval.application.domain.ApplicationStatus;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Mapper
public interface AttachmentMapper {
    int insert(AttachmentRow row);
    Optional<AttachmentRecord> findById(@Param("id") long id);
    Optional<AttachmentRecord> lockById(@Param("id") long id);
    List<Long> findBoundApplicationIds(@Param("id") long id);
    int hasAnyReference(@Param("id") long id);
    List<AttachmentView> findByApplication(@Param("applicationId") long applicationId);
    long countApplicationAttachments(@Param("applicationId") long applicationId);
    long sumApplicationAttachmentBytes(@Param("applicationId") long applicationId);
    long countExpenseAttachments(@Param("applicationId") long applicationId,
                                 @Param("expenseItemId") long expenseItemId);
    Optional<AttachmentDraftTarget> lockDraftTarget(@Param("applicationId") long applicationId);
    Optional<Long> findQuoteInApplication(@Param("applicationId") long applicationId,
                                          @Param("quoteId") long quoteId);
    Optional<Long> findExpenseItemInApplication(@Param("applicationId") long applicationId,
                                                @Param("expenseItemId") long expenseItemId);
    boolean isAttachmentField(@Param("applicationId") long applicationId,
                              @Param("fieldId") long fieldId);
    int insertBind(@Param("applicationId") long applicationId, @Param("attachmentId") long attachmentId,
                   @Param("purpose") String purpose, @Param("quoteId") Long quoteId);
    int deleteBind(@Param("applicationId") long applicationId, @Param("attachmentId") long attachmentId);
    int deleteDraftBindings(@Param("applicationId") long applicationId);
    int insertFieldAttachment(@Param("applicationId") long applicationId,
                              @Param("fieldId") long fieldId,
                              @Param("attachmentId") long attachmentId,
                              @Param("sequenceNo") int sequenceNo);
    List<AttachmentCopySource> findCopySources(@Param("applicationId") long applicationId);
    int insertReceiptByExpenseSequence(@Param("applicationId") long applicationId,
                                       @Param("expenseSequence") int expenseSequence,
                                       @Param("attachmentId") long attachmentId,
                                       @Param("receiptNo") String receiptNo);
    int insertReceipt(@Param("applicationId") long applicationId,
                      @Param("expenseItemId") long expenseItemId,
                      @Param("attachmentId") long attachmentId,
                      @Param("receiptNo") String receiptNo);
    int deleteReceipt(@Param("applicationId") long applicationId,
                      @Param("attachmentId") long attachmentId);
    List<AttachmentRecord> findUnboundBefore(@Param("cutoff") LocalDateTime cutoff,
                                              @Param("limit") int limit);
    LocalDateTime currentDatabaseTime();
    List<String> findAllStorageKeys();
    int deleteIfUnbound(@Param("id") long id, @Param("cutoff") LocalDateTime cutoff);
}
