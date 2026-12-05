package edu.zju.approval.workflow.action;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.workflow.runtime.WorkflowTaskStatus;

import java.time.Instant;

public record ActOnTaskResult(long applicationId, long workflowInstanceId, long nodeId, long taskId,
                              TaskAction action, WorkflowTaskStatus taskStatus,
                              ApplicationStatus applicationStatus, Long nextNodeId,
                              Long nextTaskId, Instant actedAt) {
    public ActOnTaskResult {
        if (applicationId <= 0 || workflowInstanceId <= 0 || nodeId <= 0 || taskId <= 0
                || action == null || taskStatus == null || applicationStatus == null || actedAt == null) {
            throw new IllegalArgumentException("task action result is incomplete");
        }
        if ((nextNodeId == null) != (nextTaskId == null)) {
            throw new IllegalArgumentException("next node and task must be present together");
        }
    }
}
