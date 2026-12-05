package edu.zju.approval.workflow.write;

import edu.zju.approval.workflow.runtime.ApprovalMode;
import edu.zju.approval.workflow.runtime.WorkflowNodeStatus;

import java.time.LocalDateTime;

public record LockedWorkflowNode(long id, long instanceId, int sequenceNo, String nodeName,
                                 ApprovalMode approvalMode, boolean conditionResultSnapshot,
                                 String ruleSnapshot, String nodeDefinitionHash,
                                 SnapshotPersistenceState ruleSnapshotState, WorkflowNodeStatus status,
                                 LocalDateTime actedAt) { }
