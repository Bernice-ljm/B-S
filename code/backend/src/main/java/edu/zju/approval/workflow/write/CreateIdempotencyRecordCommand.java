package edu.zju.approval.workflow.write;

public final class CreateIdempotencyRecordCommand {
    private Long id;
    private final long actorId;
    private final String operation;
    private final String idempotencyKey;
    private final long resourceId;
    private final int draftVersion;
    private final String requestHash;

    public CreateIdempotencyRecordCommand(long actorId, String operation, String idempotencyKey,
                                           long resourceId, int draftVersion, String requestHash) {
        if (actorId <= 0 || resourceId <= 0 || draftVersion < 0) {
            throw new IllegalArgumentException("idempotency identity and version are invalid");
        }
        if (operation == null || operation.isBlank() || operation.length() > 32
                || idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 120
                || requestHash == null || !requestHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("idempotency operation, key, or request hash is invalid");
        }
        this.actorId = actorId;
        this.operation = operation;
        this.idempotencyKey = idempotencyKey;
        this.resourceId = resourceId;
        this.draftVersion = draftVersion;
        this.requestHash = requestHash;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public long getActorId() { return actorId; }
    public String getOperation() { return operation; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public long getResourceId() { return resourceId; }
    public int getDraftVersion() { return draftVersion; }
    public String getRequestHash() { return requestHash; }
}
