package edu.zju.approval.workflow.approver;

import java.util.List;
import java.util.Objects;

public record ApproverResolutionDiagnostics(
        int rawCandidateCount,
        DiagnosticCount userStatusExcluded,
        DiagnosticCount departmentStatusExcluded,
        DiagnosticCount positionStatusExcluded,
        DiagnosticCount assignmentEffectivePeriodExcluded,
        DiagnosticCount selfApprovalExcluded,
        List<CandidateReference> candidateReferences) {

    public ApproverResolutionDiagnostics {
        if (rawCandidateCount < 0) {
            throw new IllegalArgumentException("raw candidate count must be non-negative");
        }
        Objects.requireNonNull(userStatusExcluded, "userStatusExcluded");
        Objects.requireNonNull(departmentStatusExcluded, "departmentStatusExcluded");
        Objects.requireNonNull(positionStatusExcluded, "positionStatusExcluded");
        Objects.requireNonNull(assignmentEffectivePeriodExcluded,
                "assignmentEffectivePeriodExcluded");
        Objects.requireNonNull(selfApprovalExcluded, "selfApprovalExcluded");
        candidateReferences = List.copyOf(Objects.requireNonNull(
                candidateReferences, "candidateReferences"));
        if (candidateReferences.size() != rawCandidateCount) {
            throw new IllegalArgumentException("candidate references must describe every raw candidate");
        }
    }

    public static ApproverResolutionDiagnostics notEvaluated(
            List<CandidateReference> candidateReferences) {
        var references = List.copyOf(Objects.requireNonNull(candidateReferences,
                "candidateReferences"));
        return new ApproverResolutionDiagnostics(references.size(),
                DiagnosticCount.notEvaluated(),
                DiagnosticCount.notEvaluated(),
                DiagnosticCount.notEvaluated(),
                DiagnosticCount.unavailable(),
                DiagnosticCount.notEvaluated(),
                references);
    }

    public record DiagnosticCount(DiagnosticStatus status, Integer count) {
        public DiagnosticCount {
            Objects.requireNonNull(status, "status");
            if (status == DiagnosticStatus.AVAILABLE) {
                if (count == null || count < 0) {
                    throw new IllegalArgumentException("available diagnostic count is invalid");
                }
            } else if (count != null) {
                throw new IllegalArgumentException("unavailable diagnostic count must be absent");
            }
        }

        public static DiagnosticCount available(int count) {
            return new DiagnosticCount(DiagnosticStatus.AVAILABLE, count);
        }

        public static DiagnosticCount notEvaluated() {
            return new DiagnosticCount(DiagnosticStatus.NOT_EVALUATED, null);
        }

        public static DiagnosticCount unavailable() {
            return new DiagnosticCount(DiagnosticStatus.UNAVAILABLE, null);
        }
    }

    public record CandidateReference(long userId,
                                     ApproverResolutionResult.SourceType sourceType,
                                     Long sourceAssignmentId) {
        public CandidateReference {
            if (userId <= 0) {
                throw new IllegalArgumentException("candidate user id must be positive");
            }
            Objects.requireNonNull(sourceType, "sourceType");
            if ((sourceType == ApproverResolutionResult.SourceType.DIRECT_USER)
                    != (sourceAssignmentId == null)) {
                throw new IllegalArgumentException("candidate source is inconsistent");
            }
            if (sourceAssignmentId != null && sourceAssignmentId <= 0) {
                throw new IllegalArgumentException("candidate assignment id must be positive");
            }
        }
    }

    public enum DiagnosticStatus {
        AVAILABLE,
        NOT_EVALUATED,
        UNAVAILABLE
    }
}
