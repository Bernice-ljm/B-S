package edu.zju.approval.workflow.approver;

import edu.zju.approval.organization.DepartmentRecord;
import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.definition.DirectUserRule;
import edu.zju.approval.workflow.definition.DirectUsersRule;
import edu.zju.approval.workflow.definition.FixedDepartmentDutyRule;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static edu.zju.approval.workflow.approver.ApproverResolutionDiagnostics.DiagnosticStatus;
import static edu.zju.approval.workflow.approver.ApproverResolutionResult.FailureReason;
import static edu.zju.approval.workflow.approver.ApproverResolutionResult.SourceType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultApproverResolverTests {
    private static final Instant EFFECTIVE_AT = Instant.parse("2026-07-01T01:30:00Z");
    private static final ApplicantDepartmentDutyRule DEPARTMENT_RULE =
            new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER");
    private static final FixedDepartmentDutyRule FINANCE_RULE =
            new FixedDepartmentDutyRule("FINANCE", "FINANCE_APPROVER");

    private ApproverRuleCandidateDispatcher dispatcher;
    private DefaultApproverResolver resolver;

    @BeforeEach
    void setUp() {
        dispatcher = mock(ApproverRuleCandidateDispatcher.class);
        resolver = new DefaultApproverResolver(dispatcher);
    }

    @Test
    void resolvesAnActiveDirectUserWithoutRequiringApplicantDepartmentMembership() {
        var request = request(new DirectUserRule(41), ApprovalMode.SINGLE, 2, 7);
        var user = user(41, 99L, ApproverUserStatus.ACTIVE);
        when(dispatcher.lookup(request)).thenReturn(directLookup(41, user));

        var success = success(resolver.resolve(request));

        assertThat(success.approvers()).containsExactly(
                new ApproverResolutionResult.ResolvedApprover(
                        41, SourceType.DIRECT_USER, null, 1));
        assertThat(success.diagnostics().rawCandidateCount()).isEqualTo(1);
        verify(dispatcher).lookup(request);
    }

    @Test
    void resolvesOrderedDirectUsersForMultiApproverNodes() {
        var rule = new DirectUsersRule(List.of(41L, 42L));
        var request = request(rule, ApprovalMode.ALL, 2, 7);
        when(dispatcher.lookup(request)).thenReturn(new ApproverCandidateLookup.DirectUsers(rule, List.of(
                Optional.of(user(41, 7L, ApproverUserStatus.ACTIVE)),
                Optional.of(user(42, 7L, ApproverUserStatus.ACTIVE)))));
        assertThat(success(resolver.resolve(request)).approvers())
                .extracting(ApproverResolutionResult.ResolvedApprover::userId)
                .containsExactly(41L, 42L);
    }

    @Test
    void rejectsMultiApproverSetWhenAnyUserIsMissingInactiveOrApplicant() {
        var rule = new DirectUsersRule(List.of(41L, 42L));
        var missing = request(rule, ApprovalMode.ANY_ONE, 2, 7);
        when(dispatcher.lookup(missing)).thenReturn(new ApproverCandidateLookup.DirectUsers(rule,
                List.of(Optional.of(user(41, 7L, ApproverUserStatus.ACTIVE)), Optional.empty())));
        assertFailure(resolver.resolve(missing), FailureReason.USER_NOT_FOUND);

        var self = request(rule, ApprovalMode.ALL, 42, 7);
        when(dispatcher.lookup(self)).thenReturn(new ApproverCandidateLookup.DirectUsers(rule, List.of(
                Optional.of(user(41, 7L, ApproverUserStatus.ACTIVE)),
                Optional.of(user(42, 7L, ApproverUserStatus.ACTIVE)))));
        assertFailure(resolver.resolve(self), FailureReason.SELF_APPROVAL_CONFLICT);
    }

    @Test
    void reportsMissingInactiveAndSelfDirectUsersWithoutFallback() {
        var missing = request(new DirectUserRule(404), ApprovalMode.SINGLE, 2, 7);
        when(dispatcher.lookup(missing)).thenReturn(
                new ApproverCandidateLookup.DirectUser((DirectUserRule) missing.rule(), Optional.empty()));
        assertFailure(resolver.resolve(missing), FailureReason.USER_NOT_FOUND);

        var inactive = request(new DirectUserRule(42), ApprovalMode.SINGLE, 2, 7);
        when(dispatcher.lookup(inactive)).thenReturn(directLookup(42,
                user(42, 7L, ApproverUserStatus.DISABLED)));
        var inactiveFailure = failure(resolver.resolve(inactive));
        assertThat(inactiveFailure.reason()).isEqualTo(FailureReason.ALL_CANDIDATES_INELIGIBLE);
        assertThat(inactiveFailure.diagnostics().userStatusExcluded().count()).isEqualTo(1);

        var self = request(new DirectUserRule(2), ApprovalMode.SINGLE, 2, 7);
        when(dispatcher.lookup(self)).thenReturn(directLookup(2,
                user(2, 88L, ApproverUserStatus.ACTIVE)));
        assertFailure(resolver.resolve(self), FailureReason.SELF_APPROVAL_CONFLICT);
    }

    @Test
    void resolvesTheOnlyPrimaryAndNeverUsesBackupsOrApprovalModeToCreateMoreApprovers() {
        for (var mode : ApprovalMode.values()) {
            var request = request(DEPARTMENT_RULE, mode, 2, 7);
            var primary = candidate(40, 51, PositionAssignmentType.PRIMARY);
            var candidates = List.of(
                    candidate(1, 61, PositionAssignmentType.BACKUP),
                    primary,
                    candidate(99, 62, PositionAssignmentType.BACKUP));
            when(dispatcher.lookup(request)).thenReturn(departmentLookup(candidates));

            var success = success(resolver.resolve(request));

            assertThat(success.approvers()).containsExactly(
                    new ApproverResolutionResult.ResolvedApprover(
                            51, SourceType.POSITION_ASSIGNMENT, 40L, 1));
        }
    }

    @Test
    void reportsNoCandidatesWhenThereIsNoPrimaryEvenIfBackupsExist() {
        var request = departmentRequest();
        when(dispatcher.lookup(request)).thenReturn(departmentLookup(List.of(
                candidate(11, 41, PositionAssignmentType.BACKUP),
                candidate(12, 42, PositionAssignmentType.BACKUP))));

        assertFailure(resolver.resolve(request), FailureReason.NO_CANDIDATES);
    }

    @Test
    void reportsAmbiguityForMultiplePrimariesRegardlessOfOrderIdsUsersOrEligibility() {
        var request = departmentRequest();
        var highId = candidate(90, 70, PositionAssignmentType.PRIMARY);
        var lowIdSameUser = candidate(2, 70, PositionAssignmentType.PRIMARY);
        when(dispatcher.lookup(request)).thenReturn(departmentLookup(List.of(highId, lowIdSameUser)));
        assertFailure(resolver.resolve(request), FailureReason.AMBIGUOUS_CANDIDATES);

        var reversedRequest = request(DEPARTMENT_RULE, ApprovalMode.SINGLE, 2, 8);
        var inactive = candidate(3, 10, PositionAssignmentType.PRIMARY,
                DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                ApproverUserStatus.DISABLED);
        when(dispatcher.lookup(reversedRequest)).thenReturn(
                departmentLookup(List.of(inactive, highId)));
        assertFailure(resolver.resolve(reversedRequest), FailureReason.AMBIGUOUS_CANDIDATES);
    }

    @Test
    void rejectsAUniquePrimaryWhenUserDepartmentOrPositionIsInactive() {
        assertIneligible(candidate(11, 41, PositionAssignmentType.PRIMARY,
                DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                ApproverUserStatus.DISABLED));
        assertIneligible(candidate(12, 42, PositionAssignmentType.PRIMARY,
                DepartmentStatus.DISABLED, ApprovalPositionStatus.ACTIVE,
                ApproverUserStatus.ACTIVE));
        assertIneligible(candidate(13, 43, PositionAssignmentType.PRIMARY,
                DepartmentStatus.ACTIVE, ApprovalPositionStatus.DISABLED,
                ApproverUserStatus.ACTIVE));
    }

    @Test
    void doesNotUseAnEligibleBackupWhenTheUniquePrimaryIsIneligible() {
        var request = departmentRequest();
        var primary = candidate(11, 41, PositionAssignmentType.PRIMARY,
                DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                ApproverUserStatus.DISABLED);
        var backup = candidate(12, 42, PositionAssignmentType.BACKUP);
        when(dispatcher.lookup(request)).thenReturn(departmentLookup(List.of(backup, primary)));

        assertFailure(resolver.resolve(request), FailureReason.ALL_CANDIDATES_INELIGIBLE);
    }

    @Test
    void reportsSelfApprovalForTheUniqueEligiblePrimaryWithoutUsingBackup() {
        var request = departmentRequest();
        when(dispatcher.lookup(request)).thenReturn(departmentLookup(List.of(
                candidate(12, 99, PositionAssignmentType.BACKUP),
                candidate(11, 2, PositionAssignmentType.PRIMARY))));

        var result = failure(resolver.resolve(request));

        assertThat(result.reason()).isEqualTo(FailureReason.SELF_APPROVAL_CONFLICT);
        assertThat(result.diagnostics().selfApprovalExcluded().count()).isEqualTo(1);
    }

    @Test
    void resolvesFinanceFromTheFixedScopeEvenWhenApplicantBelongsElsewhere() {
        var request = request(FINANCE_RULE, ApprovalMode.SINGLE, 2, 7);
        var finance = department(3, "FINANCE", "ACTIVE");
        when(dispatcher.lookup(request)).thenReturn(new ApproverCandidateLookup.FixedDepartmentDuty(
                FINANCE_RULE, Optional.of(finance),
                List.of(candidate(301, 6, 3, PositionAssignmentType.PRIMARY,
                        DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                        ApproverUserStatus.ACTIVE))));

        assertThat(success(resolver.resolve(request)).approvers())
                .extracting(ApproverResolutionResult.ResolvedApprover::userId)
                .containsExactly(6L);
    }

    @Test
    void reportsMissingFinanceScopeAndAppliesDutyFailuresWithinExistingFinanceScope() {
        var missing = request(FINANCE_RULE, ApprovalMode.SINGLE, 2, 7);
        when(dispatcher.lookup(missing)).thenReturn(new ApproverCandidateLookup.FixedDepartmentDuty(
                FINANCE_RULE, Optional.empty(), List.of()));
        assertFailure(resolver.resolve(missing), FailureReason.SCOPE_NOT_CONFIGURED);

        var disabledDepartment = request(FINANCE_RULE, ApprovalMode.SINGLE, 2, 8);
        when(dispatcher.lookup(disabledDepartment)).thenReturn(fixedLookup(
                department(3, "FINANCE", "DISABLED"),
                List.of(candidate(31, 6, 3, PositionAssignmentType.PRIMARY,
                        DepartmentStatus.DISABLED, ApprovalPositionStatus.ACTIVE,
                        ApproverUserStatus.ACTIVE))));
        assertFailure(resolver.resolve(disabledDepartment),
                FailureReason.ALL_CANDIDATES_INELIGIBLE);

        var noPrimary = request(FINANCE_RULE, ApprovalMode.SINGLE, 2, 9);
        when(dispatcher.lookup(noPrimary)).thenReturn(fixedLookup(
                department(3, "FINANCE", "ACTIVE"),
                List.of(candidate(32, 6, 3, PositionAssignmentType.BACKUP,
                        DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                        ApproverUserStatus.ACTIVE))));
        assertFailure(resolver.resolve(noPrimary), FailureReason.NO_CANDIDATES);

        var ambiguous = request(FINANCE_RULE, ApprovalMode.SINGLE, 2, 10);
        when(dispatcher.lookup(ambiguous)).thenReturn(fixedLookup(
                department(3, "FINANCE", "ACTIVE"), List.of(
                        candidate(33, 6, 3, PositionAssignmentType.PRIMARY,
                                DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                                ApproverUserStatus.ACTIVE),
                        candidate(34, 7, 3, PositionAssignmentType.PRIMARY,
                                DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                                ApproverUserStatus.ACTIVE))));
        assertFailure(resolver.resolve(ambiguous), FailureReason.AMBIGUOUS_CANDIDATES);
    }

    @Test
    void reportsIneligibleAndSelfFinancePrimariesWithoutCrossDepartmentFallback() {
        var finance = department(3, "FINANCE", "ACTIVE");
        var ineligible = request(FINANCE_RULE, ApprovalMode.SINGLE, 2, 7);
        when(dispatcher.lookup(ineligible)).thenReturn(fixedLookup(finance, List.of(
                candidate(31, 6, 3, PositionAssignmentType.PRIMARY,
                        DepartmentStatus.ACTIVE, ApprovalPositionStatus.DISABLED,
                        ApproverUserStatus.ACTIVE),
                candidate(41, 8, 7, PositionAssignmentType.BACKUP,
                        DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                        ApproverUserStatus.ACTIVE))));
        assertFailure(resolver.resolve(ineligible), FailureReason.ALL_CANDIDATES_INELIGIBLE);

        var self = request(FINANCE_RULE, ApprovalMode.SINGLE, 2, 8);
        when(dispatcher.lookup(self)).thenReturn(fixedLookup(finance, List.of(
                candidate(32, 2, 3, PositionAssignmentType.PRIMARY,
                        DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                        ApproverUserStatus.ACTIVE))));
        assertFailure(resolver.resolve(self), FailureReason.SELF_APPROVAL_CONFLICT);
    }

    @Test
    void preservesDiagnosticFactsWithoutInventingEffectivePeriodExclusions() {
        var request = departmentRequest();
        var candidates = List.of(
                candidate(11, 2, PositionAssignmentType.PRIMARY,
                        DepartmentStatus.DISABLED, ApprovalPositionStatus.DISABLED,
                        ApproverUserStatus.DISABLED),
                candidate(12, 9, PositionAssignmentType.BACKUP));
        when(dispatcher.lookup(request)).thenReturn(departmentLookup(candidates));

        var diagnostics = failure(resolver.resolve(request)).diagnostics();

        assertThat(diagnostics.rawCandidateCount()).isEqualTo(2);
        assertThat(diagnostics.candidateReferences()).hasSize(2);
        assertThat(diagnostics.userStatusExcluded().count()).isEqualTo(1);
        assertThat(diagnostics.departmentStatusExcluded().count()).isEqualTo(1);
        assertThat(diagnostics.positionStatusExcluded().count()).isEqualTo(1);
        assertThat(diagnostics.selfApprovalExcluded().count()).isEqualTo(1);
        assertThat(diagnostics.assignmentEffectivePeriodExcluded().status())
                .isEqualTo(DiagnosticStatus.UNAVAILABLE);
    }

    @Test
    void propagatesCandidateLookupFailuresInsteadOfInventingBusinessFailures() {
        var request = departmentRequest();
        var databaseFailure = new IllegalStateException("database unavailable");
        when(dispatcher.lookup(request)).thenThrow(databaseFailure);

        assertThatThrownBy(() -> resolver.resolve(request)).isSameAs(databaseFailure);
    }

    private void assertIneligible(ApproverCandidateRecord primary) {
        var request = request(DEPARTMENT_RULE, ApprovalMode.SINGLE, 2, primary.assignmentId());
        when(dispatcher.lookup(request)).thenReturn(departmentLookup(List.of(primary)));
        assertFailure(resolver.resolve(request), FailureReason.ALL_CANDIDATES_INELIGIBLE);
    }

    private static ApproverResolutionRequest departmentRequest() {
        return request(DEPARTMENT_RULE, ApprovalMode.SINGLE, 2, 7);
    }

    private static ApproverResolutionRequest request(
            edu.zju.approval.workflow.definition.ApproverRuleDefinition rule,
            ApprovalMode mode,
            long applicantId,
            long applicantDepartmentId) {
        return new ApproverResolutionRequest(rule, mode, applicantId, applicantDepartmentId,
                EFFECTIVE_AT);
    }

    private static ApproverCandidateLookup.DirectUser directLookup(
            long userId,
            ApproverUserRecord user) {
        return new ApproverCandidateLookup.DirectUser(new DirectUserRule(userId), Optional.of(user));
    }

    private static ApproverCandidateLookup.DepartmentDuty departmentLookup(
            List<ApproverCandidateRecord> candidates) {
        return new ApproverCandidateLookup.DepartmentDuty(DEPARTMENT_RULE, candidates);
    }

    private static ApproverCandidateLookup.FixedDepartmentDuty fixedLookup(
            DepartmentRecord department,
            List<ApproverCandidateRecord> candidates) {
        return new ApproverCandidateLookup.FixedDepartmentDuty(
                FINANCE_RULE, Optional.of(department), candidates);
    }

    private static ApproverCandidateRecord candidate(
            long assignmentId,
            long userId,
            PositionAssignmentType assignmentType) {
        return candidate(assignmentId, userId, 7, assignmentType,
                DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                ApproverUserStatus.ACTIVE);
    }

    private static ApproverCandidateRecord candidate(
            long assignmentId,
            long userId,
            PositionAssignmentType assignmentType,
            DepartmentStatus departmentStatus,
            ApprovalPositionStatus positionStatus,
            ApproverUserStatus userStatus) {
        return candidate(assignmentId, userId, 7, assignmentType,
                departmentStatus, positionStatus, userStatus);
    }

    private static ApproverCandidateRecord candidate(
            long assignmentId,
            long userId,
            long departmentId,
            PositionAssignmentType assignmentType,
            DepartmentStatus departmentStatus,
            ApprovalPositionStatus positionStatus,
            ApproverUserStatus userStatus) {
        return new ApproverCandidateRecord(
                assignmentId, userId, departmentId, assignmentId + 100, "DUTY",
                assignmentType, departmentStatus, positionStatus, userStatus,
                LocalDateTime.of(2026, 1, 1, 0, 0), null,
                LocalDateTime.of(2026, 1, 1, 0, 0), null);
    }

    private static ApproverUserRecord user(long id, Long departmentId, ApproverUserStatus status) {
        return new ApproverUserRecord(id, departmentId, "user." + id, "User " + id,
                "user." + id + "@example.test", status);
    }

    private static DepartmentRecord department(long id, String code, String status) {
        return new DepartmentRecord(id, code, code + " department", null, status,
                LocalDateTime.of(2026, 1, 1, 0, 0),
                LocalDateTime.of(2026, 1, 1, 0, 0));
    }

    private static ApproverResolutionResult.Success success(ApproverResolutionResult result) {
        assertThat(result).isInstanceOf(ApproverResolutionResult.Success.class);
        return (ApproverResolutionResult.Success) result;
    }

    private static ApproverResolutionResult.Failure failure(ApproverResolutionResult result) {
        assertThat(result).isInstanceOf(ApproverResolutionResult.Failure.class);
        return (ApproverResolutionResult.Failure) result;
    }

    private static void assertFailure(
            ApproverResolutionResult result,
            FailureReason expectedReason) {
        assertThat(failure(result).reason()).isEqualTo(expectedReason);
    }
}
