package edu.zju.approval.workflow.write;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.workflow.runtime.ApprovalAction;

import java.time.LocalDateTime;
import java.util.Objects;

public record CreateApprovalLogCommand(long applicationId, long instanceId, Long nodeId, Long taskId,
                                       long idempotencyRecordId, long actorId, ApprovalAction action,
                                       String opinion, Long fromAssigneeId, Long toAssigneeId,
                                       ApplicationStatus resultStatus, String requestKey,
                                       LocalDateTime createdAt) {
    public CreateApprovalLogCommand {
        if (applicationId <= 0 || instanceId <= 0 || idempotencyRecordId <= 0 || actorId <= 0) {
            throw new IllegalArgumentException("approval log identities must be positive");
        }
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(resultStatus, "resultStatus");
        if (requestKey == null || requestKey.isBlank() || requestKey.length() > 80) {
            throw new IllegalArgumentException("request key must contain 1..80 characters");
        }
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
