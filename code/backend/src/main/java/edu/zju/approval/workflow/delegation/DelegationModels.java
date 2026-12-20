package edu.zju.approval.workflow.delegation;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class DelegationModels {
    private DelegationModels() { }
    public record Create(@Positive long delegateId, @NotNull Instant startsAt,
                         @NotNull Instant endsAt, @NotBlank @Size(max=1000) String reason) { }
    public record Revoke(@NotBlank @Size(max=1000) String reason) { }
    public record View(long id, long delegatorId, long delegateId, long departmentId,
                       Instant startsAt, Instant endsAt, String status, String reason,
                       String revokedReason, Instant createdAt, Instant revokedAt) { }
    public record Candidate(long userId, String username, String fullName) { }
}
