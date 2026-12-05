package edu.zju.approval.workflow.write;

import edu.zju.approval.workflow.runtime.WorkflowNodeStatus;
import edu.zju.approval.workflow.snapshot.WorkflowNodeRuleSnapshot;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;

import java.util.Objects;

public final class CreateWorkflowNodeCommand {
    private Long id;
    private final long instanceId;
    private final int sequenceNo;
    private final String nodeName;
    private final edu.zju.approval.workflow.runtime.ApprovalMode approvalMode;
    private final boolean conditionResultSnapshot;
    private final String ruleSnapshot;
    private final String nodeDefinitionHash;
    private final SnapshotPersistenceState ruleSnapshotState;
    private final WorkflowNodeStatus status;

    private CreateWorkflowNodeCommand(long instanceId, WorkflowNodeRuleSnapshot snapshot,
                                      String ruleSnapshot, WorkflowNodeStatus status) {
        if (instanceId <= 0) throw new IllegalArgumentException("instance id must be positive");
        this.instanceId = instanceId;
        this.sequenceNo = snapshot.node().sequenceNo();
        this.nodeName = snapshot.node().nodeName();
        this.approvalMode = snapshot.node().approvalMode();
        this.conditionResultSnapshot = snapshot.conditionResult();
        this.ruleSnapshot = Objects.requireNonNull(ruleSnapshot, "ruleSnapshot");
        this.nodeDefinitionHash = snapshot.nodeDefinitionHash();
        this.ruleSnapshotState = SnapshotPersistenceState.READY;
        this.status = Objects.requireNonNull(status, "status");
        if (!conditionResultSnapshot && status != WorkflowNodeStatus.SKIPPED
                && status != WorkflowNodeStatus.CANCELLED) {
            throw new IllegalArgumentException("false condition requires a skipped or cancelled node");
        }
    }

    public static CreateWorkflowNodeCommand ready(long instanceId, WorkflowNodeRuleSnapshot snapshot,
                                                   WorkflowNodeStatus status, WorkflowSnapshotCodec codec) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(codec, "codec");
        return new CreateWorkflowNodeCommand(instanceId, snapshot, codec.writeRule(snapshot), status);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public long getInstanceId() { return instanceId; }
    public int getSequenceNo() { return sequenceNo; }
    public String getNodeName() { return nodeName; }
    public edu.zju.approval.workflow.runtime.ApprovalMode getApprovalMode() { return approvalMode; }
    public boolean isConditionResultSnapshot() { return conditionResultSnapshot; }
    public String getRuleSnapshot() { return ruleSnapshot; }
    public String getNodeDefinitionHash() { return nodeDefinitionHash; }
    public SnapshotPersistenceState getRuleSnapshotState() { return ruleSnapshotState; }
    public WorkflowNodeStatus getStatus() { return status; }
}
