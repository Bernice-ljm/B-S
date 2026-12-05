package edu.zju.approval.workflow.approver;

import java.time.LocalDateTime;
import java.util.Objects;

public record ApproverCandidateRecord(
        long assignmentId,
        long userId,
        long departmentId,
        long positionId,
        String dutyKey,
        PositionAssignmentType assignmentType,
        DepartmentStatus departmentStatus,
        ApprovalPositionStatus positionStatus,
        ApproverUserStatus userStatus,
        LocalDateTime assignmentEffectiveFrom,
        LocalDateTime assignmentEffectiveUntil,
        LocalDateTime positionEffectiveFrom,
        LocalDateTime positionEffectiveUntil) {

    public ApproverCandidateRecord {
        if (assignmentId <= 0 || userId <= 0 || departmentId <= 0 || positionId <= 0
                || dutyKey == null || dutyKey.isBlank() || dutyKey.length() > 64) {
            throw new IllegalArgumentException("approver candidate identity is invalid");
        }
        Objects.requireNonNull(assignmentType, "assignmentType");
        Objects.requireNonNull(departmentStatus, "departmentStatus");
        Objects.requireNonNull(positionStatus, "positionStatus");
        Objects.requireNonNull(userStatus, "userStatus");
        Objects.requireNonNull(assignmentEffectiveFrom, "assignmentEffectiveFrom");
        Objects.requireNonNull(positionEffectiveFrom, "positionEffectiveFrom");
        if (assignmentEffectiveUntil != null
                && !assignmentEffectiveUntil.isAfter(assignmentEffectiveFrom)) {
            throw new IllegalArgumentException("assignment effective period is invalid");
        }
        if (positionEffectiveUntil != null && !positionEffectiveUntil.isAfter(positionEffectiveFrom)) {
            throw new IllegalArgumentException("position effective period is invalid");
        }
    }
}
