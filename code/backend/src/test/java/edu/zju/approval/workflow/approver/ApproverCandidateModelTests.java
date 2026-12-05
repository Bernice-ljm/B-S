package edu.zju.approval.workflow.approver;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApproverCandidateModelTests {
    @Test
    void exposesDatabaseFactsWithoutInventingAssignmentStatusOrPasswordData() {
        assertThat(Arrays.stream(ApproverCandidateRecord.class.getRecordComponents())
                .map(component -> component.getName()))
                .contains("assignmentId", "assignmentType", "departmentStatus", "positionStatus",
                        "userStatus", "assignmentEffectiveFrom", "assignmentEffectiveUntil",
                        "positionEffectiveFrom", "positionEffectiveUntil")
                .doesNotContain("assignmentStatus");
        assertThat(Arrays.stream(ApproverUserRecord.class.getRecordComponents())
                .map(component -> component.getName()))
                .doesNotContain("passwordHash");
    }

    @Test
    void rejectsImpossibleDatabasePeriods() {
        LocalDateTime start = LocalDateTime.of(2026, 1, 1, 0, 0);
        assertThatThrownBy(() -> new ApproverCandidateRecord(
                1, 2, 1, 3, "DUTY", PositionAssignmentType.PRIMARY,
                DepartmentStatus.ACTIVE, ApprovalPositionStatus.ACTIVE,
                ApproverUserStatus.ACTIVE, start, start, start, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("assignment effective period");
    }
}
