package edu.zju.approval.workflow.write;

import edu.zju.approval.workflow.runtime.WorkflowTaskStatus;

import java.time.LocalDateTime;

public record LockedWorkflowTask(long id, long nodeId, long assigneeSnapshotId,
                                 long initialAssigneeId, long assigneeId,
                                 WorkflowTaskStatus status, String opinion,
                                 LocalDateTime actedAt, Long transferredFromId,
                                 LocalDateTime createdAt, LocalDateTime updatedAt) { }
