package edu.zju.approval.attachment;

import java.time.LocalDateTime;

public record AttachmentRecord(long id, long uploaderId, String storageKey, String originalName,
                               String mimeType, long sizeBytes, String sha256,
                               LocalDateTime createdAt) { }
