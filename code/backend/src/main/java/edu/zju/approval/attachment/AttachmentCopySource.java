package edu.zju.approval.attachment;

import java.time.LocalDateTime;

public record AttachmentCopySource(long id, long uploaderId, String storageKey, String originalName,
                                   String mimeType, long sizeBytes, String sha256, LocalDateTime createdAt,
                                   String purpose, Long quoteId, Long fieldId, Integer fieldSequence,
                                   Integer expenseSequence, String receiptNo) { }
