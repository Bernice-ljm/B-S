package edu.zju.approval.workflow.write;

public final class CreateWorkflowTaskCommand {
    private Long id;
    private final long nodeId;
    private final long snapshotId;
    private final long initialAssigneeId;
    private final long assigneeId;

    public CreateWorkflowTaskCommand(long nodeId, long snapshotId, long assigneeId) {
        if (nodeId <= 0 || snapshotId <= 0 || assigneeId <= 0) {
            throw new IllegalArgumentException("workflow task identities must be positive");
        }
        this.nodeId = nodeId;
        this.snapshotId = snapshotId;
        this.initialAssigneeId = assigneeId;
        this.assigneeId = assigneeId;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public long getNodeId() { return nodeId; }
    public long getSnapshotId() { return snapshotId; }
    public long getInitialAssigneeId() { return initialAssigneeId; }
    public long getAssigneeId() { return assigneeId; }
}
