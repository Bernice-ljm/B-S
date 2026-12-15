package edu.zju.approval.attachment;

import java.time.LocalDateTime;

public record AttachmentView(long id, String originalName, String mimeType,
                             long sizeBytes, LocalDateTime createdAt,
                             String purpose, Long quoteId, Long fieldId,
                             String uploaderName) { }
