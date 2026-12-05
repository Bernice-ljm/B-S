package edu.zju.approval.workflow.write;

import edu.zju.approval.workflow.runtime.WorkflowInstanceStatus;

import java.time.LocalDateTime;

public record LockedWorkflowInstance(long id, long applicationId, Long templateVersionId,
                                     String fixedWorkflowVersionKey, String definitionSnapshot,
                                     String definitionSnapshotHash,
                                     SnapshotPersistenceState definitionSnapshotState, Long currentNodeId,
                                     WorkflowInstanceStatus status, int rowVersion,
                                     LocalDateTime completedAt) { }
