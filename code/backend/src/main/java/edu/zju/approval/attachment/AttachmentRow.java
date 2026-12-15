package edu.zju.approval.attachment;

public class AttachmentRow {
    private Long id;
    private final long uploaderId;
    private final String storageKey;
    private final String originalName;
    private final String mimeType;
    private final long sizeBytes;
    private final String sha256;

    public AttachmentRow(long uploaderId, String storageKey, String originalName,
                         String mimeType, long sizeBytes, String sha256) {
        this.uploaderId = uploaderId;
        this.storageKey = storageKey;
        this.originalName = originalName;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
    }
    public Long getId() { return id; }
    public long getUploaderId() { return uploaderId; }
    public String getStorageKey() { return storageKey; }
    public String getOriginalName() { return originalName; }
    public String getMimeType() { return mimeType; }
    public long getSizeBytes() { return sizeBytes; }
    public String getSha256() { return sha256; }
}
