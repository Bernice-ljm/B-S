package edu.zju.approval.workflow.approver;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ApproverCandidateRepository {
    /**
     * Returns every time-effective assignment in ascending assignment-id order. Statuses and
     * assignment types are data only; this port does not decide candidate eligibility.
     */
    List<ApproverCandidateRecord> findEffectiveAssignments(
            long departmentId, String dutyKey, LocalDateTime effectiveAt);

    Optional<ApproverUserRecord> findUserById(long userId);
}
