package edu.zju.approval.user;

import java.time.LocalDateTime;

public record MembershipRequestRecord(
        long id,
        long userId,
        String requestType,
        String status,
        long requestedDepartmentId,
        String requestedDepartmentCode,
        String requestedDepartmentName,
        LocalDateTime createdAt) {
}
