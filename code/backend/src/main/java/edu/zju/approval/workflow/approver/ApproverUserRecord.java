package edu.zju.approval.workflow.approver;

import java.util.Objects;

public record ApproverUserRecord(
        long userId,
        Long departmentId,
        String username,
        String fullName,
        String email,
        ApproverUserStatus userStatus) {

    public ApproverUserRecord {
        if (userId <= 0 || username == null || username.isBlank()
                || fullName == null || fullName.isBlank() || email == null || email.isBlank()) {
            throw new IllegalArgumentException("approver user identity is invalid");
        }
        Objects.requireNonNull(userStatus, "userStatus");
    }
}
