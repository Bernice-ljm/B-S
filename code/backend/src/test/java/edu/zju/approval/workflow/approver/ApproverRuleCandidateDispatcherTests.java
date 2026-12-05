package edu.zju.approval.workflow.approver;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.definition.ApproverRuleJsonParser;
import edu.zju.approval.workflow.definition.DirectUserRule;
import edu.zju.approval.workflow.definition.FixedDepartmentDutyRule;
import edu.zju.approval.organization.DepartmentRecord;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.TimeZone;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApproverRuleCandidateDispatcherTests {
    private static final Instant EFFECTIVE_AT = Instant.parse("2026-07-01T01:30:00Z");

    private DirectUserCandidateQuery directUserQuery;
    private DepartmentDutyCandidateQuery departmentDutyQuery;
    private FixedDepartmentScopeQuery fixedDepartmentScopeQuery;
    private ApproverRuleCandidateDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        directUserQuery = mock(DirectUserCandidateQuery.class);
        departmentDutyQuery = mock(DepartmentDutyCandidateQuery.class);
        fixedDepartmentScopeQuery = mock(FixedDepartmentScopeQuery.class);
        dispatcher = new ApproverRuleCandidateDispatcher(
                directUserQuery, departmentDutyQuery, fixedDepartmentScopeQuery);
    }

    @Test
    void dispatchesDirectUserByRuleTypeWithoutDepartmentLookupOrEligibilityDecision() {
        var rule = new DirectUserRule(41);
        var user = new ApproverUserRecord(41, 1L, "direct.41", "Direct User",
                "direct.41@example.test", ApproverUserStatus.DISABLED);
        when(directUserQuery.findSpecifiedUser(rule)).thenReturn(Optional.of(user));

        var lookup = dispatcher.lookup(request(rule));

        assertThat(lookup).isInstanceOf(ApproverCandidateLookup.DirectUser.class);
        assertThat(((ApproverCandidateLookup.DirectUser) lookup).user()).contains(user);
        verify(directUserQuery).findSpecifiedUser(rule);
        verify(departmentDutyQuery, never()).findCandidates(anyLong(), any(), any());
        verify(fixedDepartmentScopeQuery, never()).findByCode(any());
    }

    @Test
    void parsesAndDispatchesCourseDepartmentManagerRuleWithExplicitTimeConversion() {
        var parsed = new ApproverRuleJsonParser(new ObjectMapper()).parse(
                "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}",
                "DEPARTMENT_MANAGER");
        var rule = (ApplicantDepartmentDutyRule) parsed;
        var expectedTime = LocalDateTime.of(2026, 7, 1, 9, 30);
        var candidates = List.of(candidate(90, 51), candidate(2, 52));
        when(departmentDutyQuery.findCandidates(7, rule, expectedTime))
                .thenReturn(candidates);

        var lookup = dispatcher.lookup(request(rule));

        assertThat(lookup).isInstanceOf(ApproverCandidateLookup.DepartmentDuty.class);
        var departmentLookup = (ApproverCandidateLookup.DepartmentDuty) lookup;
        assertThat(departmentLookup.candidates()).containsExactlyElementsOf(candidates);
        assertThat(departmentLookup).isNotInstanceOf(ApproverResolutionResult.class);
        verify(departmentDutyQuery).findCandidates(7, rule, expectedTime);
        verify(directUserQuery, never()).findSpecifiedUser(any());
        verify(fixedDepartmentScopeQuery, never()).findByCode(any());
    }

    @Test
    void dispatchesFixedDepartmentDutyUsingDepartmentCodeInsteadOfApplicantDepartment() {
        var rule = new FixedDepartmentDutyRule("FINANCE", "FINANCE_APPROVER");
        var department = department(3, "FINANCE", "ACTIVE");
        var candidates = List.of(candidate(301, 6));
        when(fixedDepartmentScopeQuery.findByCode("FINANCE")).thenReturn(Optional.of(department));
        when(departmentDutyQuery.findFixedDepartmentCandidates(3, rule,
                LocalDateTime.of(2026, 7, 1, 9, 30))).thenReturn(candidates);

        var lookup = dispatcher.lookup(request(rule));

        assertThat(lookup).isInstanceOf(ApproverCandidateLookup.FixedDepartmentDuty.class);
        var fixedLookup = (ApproverCandidateLookup.FixedDepartmentDuty) lookup;
        assertThat(fixedLookup.department()).contains(department);
        assertThat(fixedLookup.candidates()).containsExactlyElementsOf(candidates);
        verify(fixedDepartmentScopeQuery).findByCode("FINANCE");
        verify(departmentDutyQuery).findFixedDepartmentCandidates(
                3, rule, LocalDateTime.of(2026, 7, 1, 9, 30));
        verify(directUserQuery, never()).findSpecifiedUser(any());
    }

    @Test
    void preservesMissingFixedDepartmentAsScopeLookupWithoutGuessingAnId() {
        var rule = new FixedDepartmentDutyRule("MISSING", "FINANCE_APPROVER");
        when(fixedDepartmentScopeQuery.findByCode("MISSING")).thenReturn(Optional.empty());

        var lookup = (ApproverCandidateLookup.FixedDepartmentDuty) dispatcher.lookup(request(rule));

        assertThat(lookup.department()).isEmpty();
        assertThat(lookup.candidates()).isEmpty();
        verify(departmentDutyQuery, never()).findCandidates(anyLong(), any(), any());
    }

    @Test
    void convertsEveryResolutionInstantUsingTheFixedDatabaseZone() {
        assertThat(ApproverDatabaseTime.DATABASE_ZONE).isEqualTo(ZoneId.of("Asia/Shanghai"));
        assertThat(ApproverDatabaseTime.fromInstant(EFFECTIVE_AT))
                .isEqualTo(LocalDateTime.of(2026, 7, 1, 9, 30));
        assertThat(ApproverDatabaseTime.fromInstant(EFFECTIVE_AT))
                .isNotEqualTo(LocalDateTime.ofInstant(EFFECTIVE_AT, ZoneId.of("UTC")));
    }

    @Test
    void conversionDoesNotDependOnTheJvmDefaultTimeZone() {
        var original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Phoenix"));
            assertThat(ApproverDatabaseTime.fromInstant(EFFECTIVE_AT))
                    .isEqualTo(LocalDateTime.of(2026, 7, 1, 9, 30));
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void passesConvertedLeftAndRightBoundaryInstantsWithoutChangingTheirSemantics() {
        var rule = new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER");
        var leftBoundary = Instant.parse("2026-07-01T00:00:00Z");
        var rightBoundary = Instant.parse("2026-07-02T00:00:00Z");
        when(departmentDutyQuery.findCandidates(anyLong(), any(), any()))
                .thenReturn(List.of());

        dispatcher.lookup(request(rule, leftBoundary));
        dispatcher.lookup(request(rule, rightBoundary));

        verify(departmentDutyQuery).findCandidates(
                7, rule, LocalDateTime.of(2026, 7, 1, 8, 0));
        verify(departmentDutyQuery).findCandidates(
                7, rule, LocalDateTime.of(2026, 7, 2, 8, 0));
    }

    @Test
    void preservesEveryCandidateAndDoesNotTreatAssignmentOrderAsPriority() {
        var rule = new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER");
        var higherAssignmentIdFirst = candidate(90, 51);
        var lowerAssignmentIdSecond = candidate(2, 52);
        var original = new java.util.ArrayList<>(List.of(
                higherAssignmentIdFirst, lowerAssignmentIdSecond));
        when(departmentDutyQuery.findCandidates(7, rule,
                LocalDateTime.of(2026, 7, 1, 9, 30))).thenReturn(original);

        var lookup = (ApproverCandidateLookup.DepartmentDuty) dispatcher.lookup(request(rule));

        assertThat(lookup.candidates())
                .containsExactly(higherAssignmentIdFirst, lowerAssignmentIdSecond);
        original.clear();
        assertThat(lookup.candidates()).hasSize(2);
        assertThatThrownBy(() -> lookup.candidates().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void propagatesInfrastructureFailureInsteadOfReturningBusinessFailure() {
        var rule = new DirectUserRule(44);
        var databaseFailure = new IllegalStateException("database unavailable");
        when(directUserQuery.findSpecifiedUser(rule)).thenThrow(databaseFailure);

        assertThatThrownBy(() -> dispatcher.lookup(request(rule)))
                .isSameAs(databaseFailure);
    }

    private static ApproverResolutionRequest request(
            edu.zju.approval.workflow.definition.ApproverRuleDefinition rule) {
        return request(rule, EFFECTIVE_AT);
    }

    private static ApproverResolutionRequest request(
            edu.zju.approval.workflow.definition.ApproverRuleDefinition rule,
            Instant effectiveAt) {
        return new ApproverResolutionRequest(
                rule, ApprovalMode.SINGLE, 2, 7, effectiveAt);
    }

    private static ApproverCandidateRecord candidate(long assignmentId, long userId) {
        return new ApproverCandidateRecord(
                assignmentId, userId, 7, assignmentId + 100, "DEPARTMENT_MANAGER",
                PositionAssignmentType.PRIMARY, DepartmentStatus.ACTIVE,
                ApprovalPositionStatus.ACTIVE, ApproverUserStatus.ACTIVE,
                LocalDateTime.of(2026, 1, 1, 0, 0), null,
                LocalDateTime.of(2026, 1, 1, 0, 0), null);
    }

    private static DepartmentRecord department(long id, String code, String status) {
        return new DepartmentRecord(id, code, code + " department", null, status,
                LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 1, 0, 0));
    }
}
