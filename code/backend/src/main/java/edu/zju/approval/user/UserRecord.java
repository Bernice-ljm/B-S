package edu.zju.approval.user;

import java.time.LocalDateTime;

public record UserRecord(
        Long id,
        Long departmentId,
        String username,
        String fullName,
        String email,
        String passwordHash,
        String status,
        Long authorizationVersion,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public UserRecord(Long id, Long departmentId, String username, String fullName, String email,
                      String passwordHash, String status, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this(id, departmentId, username, fullName, email, passwordHash, status, 0L, createdAt, updatedAt);
    }
}
