package edu.zju.approval.workflow.write;

import edu.zju.approval.workflow.approver.ApproverResolutionResult;

import java.util.Objects;

public final class CreateAssigneeSnapshotCommand {
    private Long id;
    private final long nodeId;
    private final long assigneeId;
    private final int assigneeSequenceNo;
    private final ApproverResolutionResult.SourceType resolutionType;
    private final Long sourceAssignmentId;

    public CreateAssigneeSnapshotCommand(long nodeId, ApproverResolutionResult.ResolvedApprover approver) {
        if (nodeId <= 0) throw new IllegalArgumentException("node id must be positive");
        Objects.requireNonNull(approver, "approver");
        this.nodeId = nodeId;
        this.assigneeId = approver.userId();
        this.assigneeSequenceNo = approver.sequenceNo();
        this.resolutionType = approver.sourceType();
        this.sourceAssignmentId = approver.sourceAssignmentId();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public long getNodeId() { return nodeId; }
    public long getAssigneeId() { return assigneeId; }
    public int getAssigneeSequenceNo() { return assigneeSequenceNo; }
    public ApproverResolutionResult.SourceType getResolutionType() { return resolutionType; }
    public Long getSourceAssignmentId() { return sourceAssignmentId; }
}
