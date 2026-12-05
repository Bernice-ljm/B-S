package edu.zju.approval.workflow.approver;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

public sealed interface ApproverResolutionResult
        permits ApproverResolutionResult.Success, ApproverResolutionResult.Failure {

    record Success(List<ResolvedApprover> approvers,
                   ApproverResolutionDiagnostics diagnostics)
            implements ApproverResolutionResult {
        public Success {
            approvers = List.copyOf(Objects.requireNonNull(approvers, "approvers"));
            Objects.requireNonNull(diagnostics, "diagnostics");
            if (approvers.isEmpty()) {
                throw new IllegalArgumentException("successful resolution requires approvers");
            }
            var userIds = new HashSet<Long>();
            var sequenceNumbers = new HashSet<Integer>();
            for (var approver : approvers) {
                Objects.requireNonNull(approver, "approver");
                if (!userIds.add(approver.userId())) {
                    throw new IllegalArgumentException("successful resolution contains duplicate users");
                }
                if (!sequenceNumbers.add(approver.sequenceNo())) {
                    throw new IllegalArgumentException("successful resolution contains duplicate sequences");
                }
            }
        }
    }

    record Failure(FailureReason reason,
                   ApproverResolutionDiagnostics diagnostics)
            implements ApproverResolutionResult {
        public Failure {
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(diagnostics, "diagnostics");
        }
    }

    record ResolvedApprover(long userId,
                            SourceType sourceType,
                            Long sourceAssignmentId,
                            int sequenceNo) {
        public ResolvedApprover {
            if (userId <= 0 || sequenceNo <= 0) {
                throw new IllegalArgumentException("resolved approver identity is invalid");
            }
            Objects.requireNonNull(sourceType, "sourceType");
            if ((sourceType == SourceType.DIRECT_USER) != (sourceAssignmentId == null)) {
                throw new IllegalArgumentException("resolved approver source is inconsistent");
            }
            if (sourceAssignmentId != null && sourceAssignmentId <= 0) {
                throw new IllegalArgumentException("source assignment id must be positive");
            }
        }
    }

    enum SourceType {
        DIRECT_USER,
        POSITION_ASSIGNMENT
    }

    enum FailureReason {
        USER_NOT_FOUND,
        NO_CANDIDATES,
        ALL_CANDIDATES_INELIGIBLE,
        AMBIGUOUS_CANDIDATES,
        SELF_APPROVAL_CONFLICT,
        SCOPE_NOT_CONFIGURED,
        INVALID_RULE,
        INVALID_RESOLUTION_CONTEXT
    }
}
