package edu.zju.approval.workflow.approver;

import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DepartmentDutyCandidateQueryTests {
    private static final LocalDateTime EFFECTIVE_AT = LocalDateTime.of(2026, 7, 1, 9, 30);

    private ApproverCandidateRepository repository;
    private DepartmentDutyCandidateQuery query;

    @BeforeEach
    void setUp() {
        repository = mock(ApproverCandidateRepository.class);
        query = new DepartmentDutyCandidateQuery(repository);
    }

    @Test
    void passesDepartmentDutyAndTimeAndPreservesEveryAssignment() {
        var primary = candidate(11, 41, PositionAssignmentType.PRIMARY,
                DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                ApproverUserStatus.ACTIVE);
        var backupForSameUser = candidate(12, 41, PositionAssignmentType.BACKUP,
                DepartmentStatus.DISABLED, ApprovalPositionStatus.DISABLED,
                ApproverUserStatus.DISABLED);
        var repositoryResult = new ArrayList<>(List.of(primary, backupForSameUser));
        when(repository.findEffectiveAssignments(7, "DEPARTMENT_MANAGER", EFFECTIVE_AT))
                .thenReturn(repositoryResult);

        var result = query.findCandidates(7,
                new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"), EFFECTIVE_AT);

        assertThat(result).containsExactly(primary, backupForSameUser);
        assertThat(result).extracting(ApproverCandidateRecord::assignmentType)
                .containsExactly(PositionAssignmentType.PRIMARY, PositionAssignmentType.BACKUP);
        assertThat(result).extracting(ApproverCandidateRecord::userId)
                .containsExactly(41L, 41L);
        assertThat(result.get(1).departmentStatus()).isEqualTo(DepartmentStatus.DISABLED);
        assertThat(result.get(1).positionStatus()).isEqualTo(ApprovalPositionStatus.DISABLED);
        assertThat(result.get(1).userStatus()).isEqualTo(ApproverUserStatus.DISABLED);
        verify(repository).findEffectiveAssignments(7, "DEPARTMENT_MANAGER", EFFECTIVE_AT);
        verify(repository, never()).findUserById(anyLong());

        repositoryResult.clear();
        assertThat(result).containsExactly(primary, backupForSameUser);
        assertThatThrownBy(() -> result.clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void returnsAnEmptyImmutableCollectionWithoutInventingFailure() {
        when(repository.findEffectiveAssignments(8, "UNASSIGNED_DUTY", EFFECTIVE_AT))
                .thenReturn(List.of());

        var result = query.findCandidates(8,
                new ApplicantDepartmentDutyRule("UNASSIGNED_DUTY"), EFFECTIVE_AT);

        assertThat(result).isEmpty();
        assertThatThrownBy(() -> result.add(candidate(13, 42, PositionAssignmentType.PRIMARY,
                DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                ApproverUserStatus.ACTIVE)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void propagatesRepositoryFailureInsteadOfReportingNoCandidates() {
        var failure = new IllegalStateException("database unavailable");
        when(repository.findEffectiveAssignments(9, "FINANCE_APPROVER", EFFECTIVE_AT))
                .thenThrow(failure);

        assertThatThrownBy(() -> query.findCandidates(9,
                new ApplicantDepartmentDutyRule("FINANCE_APPROVER"), EFFECTIVE_AT))
                .isSameAs(failure);
    }

    @Test
    void rejectsInvalidQueryContextBeforeRepositoryAccess() {
        var rule = new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER");

        assertThatThrownBy(() -> query.findCandidates(0, rule, EFFECTIVE_AT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> query.findCandidates(1, null, EFFECTIVE_AT))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> query.findCandidates(1, rule, null))
                .isInstanceOf(NullPointerException.class);
        verify(repository, never()).findEffectiveAssignments(anyLong(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any());
    }

    private static ApproverCandidateRecord candidate(
            long assignmentId,
            long userId,
            PositionAssignmentType assignmentType,
            DepartmentStatus departmentStatus,
            ApprovalPositionStatus positionStatus,
            ApproverUserStatus userStatus) {
        return new ApproverCandidateRecord(
                assignmentId, userId, 7, assignmentId + 100, "DEPARTMENT_MANAGER",
                assignmentType, departmentStatus, positionStatus, userStatus,
                LocalDateTime.of(2026, 1, 1, 0, 0), null,
                LocalDateTime.of(2026, 1, 1, 0, 0), null);
    }
}
