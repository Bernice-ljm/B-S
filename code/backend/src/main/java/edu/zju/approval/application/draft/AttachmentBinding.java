package edu.zju.approval.application.draft;

import java.time.LocalDateTime;

public record AttachmentBinding(long applicationId, long attachmentId,
                                AttachmentPurpose purpose, Long quoteId,
                                LocalDateTime boundAt, long uploaderId,
                                String originalName, String mimeType, long sizeBytes,
                                String sha256, LocalDateTime attachmentCreatedAt) {
}
