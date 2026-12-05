package edu.zju.approval.workflow.write;

import java.time.LocalDateTime;

public record LockedWorkflowAssigneeSnapshot(long id, long nodeId, long assigneeId,
                                              int assigneeSequenceNo, String resolutionType,
                                              Long sourceAssignmentId, LocalDateTime createdAt) { }
