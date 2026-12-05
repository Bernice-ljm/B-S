package edu.zju.approval.workflow.runtime;

import java.util.List;

public record WorkflowNodeDecision(
        WorkflowNodeStatus targetStatus,
        List<Long> pendingTaskIdsToCancel) {

    public WorkflowNodeDecision {
        if (targetStatus != WorkflowNodeStatus.PENDING
                && targetStatus != WorkflowNodeStatus.APPROVED
                && targetStatus != WorkflowNodeStatus.REJECTED) {
            throw new IllegalArgumentException("A decision must target PENDING, APPROVED, or REJECTED");
        }
        pendingTaskIdsToCancel = List.copyOf(pendingTaskIdsToCancel);
    }
}
