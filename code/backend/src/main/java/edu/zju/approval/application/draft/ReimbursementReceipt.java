package edu.zju.approval.application.draft;

import java.time.LocalDateTime;

public record ReimbursementReceipt(long expenseItemId, long attachmentId,
                                   long reimbursementId, String receiptNo,
                                   long uploaderId, String originalName, String mimeType,
                                   long sizeBytes, String sha256, LocalDateTime attachmentCreatedAt,
                                   String uploaderName) {
}
