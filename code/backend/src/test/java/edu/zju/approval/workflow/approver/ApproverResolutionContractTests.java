package edu.zju.approval.workflow.approver;

import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;

import static edu.zju.approval.workflow.approver.ApproverResolutionDiagnostics.CandidateReference;
import static edu.zju.approval.workflow.approver.ApproverResolutionDiagnostics.DiagnosticCount;
import static edu.zju.approval.workflow.approver.ApproverResolutionDiagnostics.DiagnosticStatus;
import static edu.zju.approval.workflow.approver.ApproverResolutionResult.FailureReason;
import static edu.zju.approval.workflow.approver.ApproverResolutionResult.ResolvedApprover;
import static edu.zju.approval.workflow.approver.ApproverResolutionResult.SourceType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApproverResolutionContractTests {
    private static final Instant EFFECTIVE_AT = Instant.parse("2026-07-01T01:30:00Z");

    @Test
    void validatesEveryRequiredResolutionRequestField() {
        var rule = new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER");
        var valid = new ApproverResolutionRequest(
                rule, ApprovalMode.SINGLE, 2, 1, EFFECTIVE_AT);
        assertThat(valid.effectiveAt()).isEqualTo(EFFECTIVE_AT);
        assertThat(Arrays.stream(ApproverResolutionRequest.class.getRecordComponents())
                .map(component -> component.getName()))
                .doesNotContain("effectiveTimeZone");

        assertThatThrownBy(() -> new ApproverResolutionRequest(
                null, ApprovalMode.SINGLE, 2, 1, EFFECTIVE_AT))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ApproverResolutionRequest(
                rule, null, 2, 1, EFFECTIVE_AT))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ApproverResolutionRequest(
                rule, ApprovalMode.SINGLE, 0, 1, EFFECTIVE_AT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ApproverResolutionRequest(
                rule, ApprovalMode.SINGLE, 2, 0, EFFECTIVE_AT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ApproverResolutionRequest(
                rule, ApprovalMode.SINGLE, 2, 1, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void successIsImmutableAndRejectsDuplicateUsersWithoutChoosingAssignmentSource() {
        var original = new ArrayList<>(List.of(
                new ResolvedApprover(3, SourceType.POSITION_ASSIGNMENT, 11L, 1)));
        var diagnostics = diagnostics(List.of(
                new CandidateReference(3, SourceType.POSITION_ASSIGNMENT, 11L)));
        var success = new ApproverResolutionResult.Success(original, diagnostics);

        original.clear();
        assertThat(success.approvers()).hasSize(1);
        assertThatThrownBy(() -> success.approvers().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> new ApproverResolutionResult.Success(List.of(
                new ResolvedApprover(3, SourceType.POSITION_ASSIGNMENT, 11L, 1),
                new ResolvedApprover(3, SourceType.POSITION_ASSIGNMENT, 12L, 2)), diagnostics))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicate users");
    }

    @Test
    void enforcesSourceProvenanceWithoutDefiningSelectionPolicy() {
        assertThat(new ResolvedApprover(9, SourceType.DIRECT_USER, null, 1)
                .sourceAssignmentId()).isNull();
        assertThat(new ResolvedApprover(9, SourceType.POSITION_ASSIGNMENT, 21L, 1)
                .sourceAssignmentId()).isEqualTo(21L);
        assertThatThrownBy(() -> new ResolvedApprover(
                9, SourceType.DIRECT_USER, 21L, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ResolvedApprover(
                9, SourceType.POSITION_ASSIGNMENT, null, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void failureReasonsAreCompleteAndFailureIsImmutable() {
        assertThat(EnumSet.allOf(FailureReason.class)).containsExactlyInAnyOrder(
                FailureReason.USER_NOT_FOUND,
                FailureReason.NO_CANDIDATES,
                FailureReason.ALL_CANDIDATES_INELIGIBLE,
                FailureReason.AMBIGUOUS_CANDIDATES,
                FailureReason.SELF_APPROVAL_CONFLICT,
                FailureReason.SCOPE_NOT_CONFIGURED,
                FailureReason.INVALID_RULE,
                FailureReason.INVALID_RESOLUTION_CONTEXT);
        var failure = new ApproverResolutionResult.Failure(
                FailureReason.AMBIGUOUS_CANDIDATES, diagnostics(List.of()));
        assertThat(failure.reason()).isEqualTo(FailureReason.AMBIGUOUS_CANDIDATES);
        assertThatThrownBy(() -> new ApproverResolutionResult.Failure(null, diagnostics(List.of())))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void diagnosticsDistinguishNotEvaluatedFromUnavailableData() {
        var reference = new CandidateReference(3, SourceType.POSITION_ASSIGNMENT, 11L);
        var original = new ArrayList<>(List.of(reference));
        var diagnostics = ApproverResolutionDiagnostics.notEvaluated(original);

        original.clear();
        assertThat(diagnostics.rawCandidateCount()).isEqualTo(1);
        assertThat(diagnostics.candidateReferences()).containsExactly(reference);
        assertThat(diagnostics.userStatusExcluded().status())
                .isEqualTo(DiagnosticStatus.NOT_EVALUATED);
        assertThat(diagnostics.assignmentEffectivePeriodExcluded().status())
                .isEqualTo(DiagnosticStatus.UNAVAILABLE);
        assertThatThrownBy(() -> diagnostics.candidateReferences().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> new DiagnosticCount(DiagnosticStatus.UNAVAILABLE, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static ApproverResolutionDiagnostics diagnostics(
            List<CandidateReference> references) {
        return new ApproverResolutionDiagnostics(references.size(),
                DiagnosticCount.notEvaluated(),
                DiagnosticCount.notEvaluated(),
                DiagnosticCount.notEvaluated(),
                DiagnosticCount.unavailable(),
                DiagnosticCount.notEvaluated(),
                references);
    }
}
