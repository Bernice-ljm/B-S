package edu.zju.approval.workflow.approver;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

import static edu.zju.approval.workflow.approver.ApproverResolutionDiagnostics.CandidateReference;
import static edu.zju.approval.workflow.approver.ApproverResolutionDiagnostics.DiagnosticCount;
import static edu.zju.approval.workflow.approver.ApproverResolutionResult.FailureReason;
import static edu.zju.approval.workflow.approver.ApproverResolutionResult.ResolvedApprover;
import static edu.zju.approval.workflow.approver.ApproverResolutionResult.SourceType;

/**
 * Applies the single-approver policy to raw candidate facts. It does not create workflow state or
 * persist the resolution.
 */
@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public final class DefaultApproverResolver implements ApproverResolver {
    private final ApproverRuleCandidateDispatcher candidateDispatcher;

    public DefaultApproverResolver(ApproverRuleCandidateDispatcher candidateDispatcher) {
        this.candidateDispatcher = Objects.requireNonNull(candidateDispatcher, "candidateDispatcher");
    }

    @Override
    public ApproverResolutionResult resolve(ApproverResolutionRequest request) {
        Objects.requireNonNull(request, "request");
        return switch (candidateDispatcher.lookup(request)) {
            case ApproverCandidateLookup.DirectUser lookup -> resolveDirectUser(request, lookup);
            case ApproverCandidateLookup.DirectUsers lookup -> resolveDirectUsers(request, lookup);
            case ApproverCandidateLookup.DepartmentDuty lookup ->
                    resolveDepartmentDuty(request, lookup.candidates());
            case ApproverCandidateLookup.FixedDepartmentDuty lookup -> lookup.department().isEmpty()
                    ? failure(FailureReason.SCOPE_NOT_CONFIGURED,
                            dutyDiagnostics(request, lookup.candidates()))
                    : resolveDepartmentDuty(request, lookup.candidates());
        };
    }

    private ApproverResolutionResult resolveDirectUsers(
            ApproverResolutionRequest request,
            ApproverCandidateLookup.DirectUsers lookup) {
        var present = lookup.users().stream().flatMap(java.util.Optional::stream).toList();
        var diagnostics = directUsersDiagnostics(request, present);
        if (present.size() != lookup.rule().userIds().size()) {
            return failure(FailureReason.USER_NOT_FOUND, diagnostics);
        }
        if (present.stream().anyMatch(user -> user.userStatus() != ApproverUserStatus.ACTIVE)) {
            return failure(FailureReason.ALL_CANDIDATES_INELIGIBLE, diagnostics);
        }
        if (present.stream().anyMatch(user -> user.userId() == request.applicantId())) {
            return failure(FailureReason.SELF_APPROVAL_CONFLICT, diagnostics);
        }
        var approvers = java.util.stream.IntStream.range(0, present.size())
                .mapToObj(index -> new ResolvedApprover(present.get(index).userId(),
                        SourceType.DIRECT_USER, null, index + 1))
                .toList();
        return new ApproverResolutionResult.Success(approvers, diagnostics);
    }

    private ApproverResolutionResult resolveDirectUser(
            ApproverResolutionRequest request,
            ApproverCandidateLookup.DirectUser lookup) {
        if (lookup.user().isEmpty()) {
            return failure(FailureReason.USER_NOT_FOUND, directUserDiagnostics(request, null));
        }

        var user = lookup.user().orElseThrow();
        var diagnostics = directUserDiagnostics(request, user);
        if (user.userStatus() != ApproverUserStatus.ACTIVE) {
            return failure(FailureReason.ALL_CANDIDATES_INELIGIBLE, diagnostics);
        }
        if (user.userId() == request.applicantId()) {
            return failure(FailureReason.SELF_APPROVAL_CONFLICT, diagnostics);
        }

        return success(new ResolvedApprover(user.userId(), SourceType.DIRECT_USER, null, 1),
                diagnostics);
    }

    private ApproverResolutionResult resolveDepartmentDuty(
            ApproverResolutionRequest request,
            List<ApproverCandidateRecord> candidates) {
        var diagnostics = dutyDiagnostics(request, candidates);
        var primaryCandidates = candidates.stream()
                .filter(candidate -> candidate.assignmentType() == PositionAssignmentType.PRIMARY)
                .toList();

        if (primaryCandidates.isEmpty()) {
            return failure(FailureReason.NO_CANDIDATES, diagnostics);
        }
        // Ambiguity is a configuration fact. Do not hide it by filtering or ordering assignments.
        if (primaryCandidates.size() > 1) {
            return failure(FailureReason.AMBIGUOUS_CANDIDATES, diagnostics);
        }

        var primary = primaryCandidates.getFirst();
        if (!isEligible(primary)) {
            return failure(FailureReason.ALL_CANDIDATES_INELIGIBLE, diagnostics);
        }
        if (primary.userId() == request.applicantId()) {
            return failure(FailureReason.SELF_APPROVAL_CONFLICT, diagnostics);
        }

        return success(new ResolvedApprover(primary.userId(), SourceType.POSITION_ASSIGNMENT,
                primary.assignmentId(), 1), diagnostics);
    }

    private static boolean isEligible(ApproverCandidateRecord candidate) {
        return candidate.userStatus() == ApproverUserStatus.ACTIVE
                && candidate.departmentStatus() == DepartmentStatus.ACTIVE
                && candidate.positionStatus() == ApprovalPositionStatus.ACTIVE;
    }

    private static ApproverResolutionDiagnostics directUserDiagnostics(
            ApproverResolutionRequest request,
            ApproverUserRecord user) {
        var references = user == null
                ? List.<CandidateReference>of()
                : List.of(new CandidateReference(user.userId(), SourceType.DIRECT_USER, null));
        return new ApproverResolutionDiagnostics(
                references.size(),
                DiagnosticCount.available(user != null && user.userStatus() != ApproverUserStatus.ACTIVE
                        ? 1 : 0),
                DiagnosticCount.notEvaluated(),
                DiagnosticCount.notEvaluated(),
                DiagnosticCount.unavailable(),
                DiagnosticCount.available(user != null && user.userId() == request.applicantId()
                        ? 1 : 0),
                references);
    }

    private static ApproverResolutionDiagnostics directUsersDiagnostics(
            ApproverResolutionRequest request,
            List<ApproverUserRecord> users) {
        var references = users.stream()
                .map(user -> new CandidateReference(user.userId(), SourceType.DIRECT_USER, null))
                .toList();
        return new ApproverResolutionDiagnostics(
                references.size(),
                DiagnosticCount.available(countUsers(users,
                        user -> user.userStatus() != ApproverUserStatus.ACTIVE)),
                DiagnosticCount.notEvaluated(),
                DiagnosticCount.notEvaluated(),
                DiagnosticCount.unavailable(),
                DiagnosticCount.available(countUsers(users,
                        user -> user.userId() == request.applicantId())),
                references);
    }

    private static int countUsers(List<ApproverUserRecord> users,
                                  java.util.function.Predicate<ApproverUserRecord> predicate) {
        return Math.toIntExact(users.stream().filter(predicate).count());
    }

    private static ApproverResolutionDiagnostics dutyDiagnostics(
            ApproverResolutionRequest request,
            List<ApproverCandidateRecord> candidates) {
        var immutableCandidates = List.copyOf(Objects.requireNonNull(candidates, "candidates"));
        var references = immutableCandidates.stream()
                .map(candidate -> new CandidateReference(candidate.userId(),
                        SourceType.POSITION_ASSIGNMENT, candidate.assignmentId()))
                .toList();
        return new ApproverResolutionDiagnostics(
                references.size(),
                DiagnosticCount.available(count(immutableCandidates,
                        candidate -> candidate.userStatus() != ApproverUserStatus.ACTIVE)),
                DiagnosticCount.available(count(immutableCandidates,
                        candidate -> candidate.departmentStatus() != DepartmentStatus.ACTIVE)),
                DiagnosticCount.available(count(immutableCandidates,
                        candidate -> candidate.positionStatus() != ApprovalPositionStatus.ACTIVE)),
                // The repository already applies the effective-period predicate, so excluded rows
                // are intentionally not observable at this layer.
                DiagnosticCount.unavailable(),
                DiagnosticCount.available(count(immutableCandidates,
                        candidate -> candidate.userId() == request.applicantId())),
                references);
    }

    private static int count(
            List<ApproverCandidateRecord> candidates,
            java.util.function.Predicate<ApproverCandidateRecord> predicate) {
        return Math.toIntExact(candidates.stream().filter(predicate).count());
    }

    private static ApproverResolutionResult success(
            ResolvedApprover approver,
            ApproverResolutionDiagnostics diagnostics) {
        return new ApproverResolutionResult.Success(List.of(approver), diagnostics);
    }

    private static ApproverResolutionResult failure(
            FailureReason reason,
            ApproverResolutionDiagnostics diagnostics) {
        return new ApproverResolutionResult.Failure(reason, diagnostics);
    }
}
