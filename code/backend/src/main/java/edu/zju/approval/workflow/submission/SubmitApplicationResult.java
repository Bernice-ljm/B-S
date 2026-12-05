package edu.zju.approval.workflow.submission;

import edu.zju.approval.application.domain.ApplicationStatus;

import java.time.Instant;

public record SubmitApplicationResult(long applicationId, long workflowInstanceId,
                                      long currentNodeId, long currentTaskId,
                                      ApplicationStatus applicationStatus, Instant submittedAt) {
    public SubmitApplicationResult {
        if (applicationId <= 0 || workflowInstanceId <= 0 || currentNodeId <= 0 || currentTaskId <= 0) {
            throw new IllegalArgumentException("submission result identities must be positive");
        }
        if (applicationStatus != ApplicationStatus.IN_APPROVAL || submittedAt == null) {
            throw new IllegalArgumentException("submission result must describe an in-approval application");
        }
    }
}
