package edu.zju.approval.application.draft;

import java.time.LocalDateTime;

public record ApplicationFieldAttachment(long applicationId, long templateFieldId,
                                         long attachmentId, int sequenceNo,
                                         long uploaderId, String originalName,
                                         String mimeType, long sizeBytes, String sha256,
                                         LocalDateTime attachmentCreatedAt) {
}
