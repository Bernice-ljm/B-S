package edu.zju.approval.workflow.approver;

import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.definition.FixedDepartmentDutyRule;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/** Loads effective duty assignments for a department. */
@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
@Transactional(readOnly = true)
public class DepartmentDutyCandidateQuery {
    private final ApproverCandidateRepository candidateRepository;

    public DepartmentDutyCandidateQuery(ApproverCandidateRepository candidateRepository) {
        this.candidateRepository = Objects.requireNonNull(candidateRepository, "candidateRepository");
    }

    public List<ApproverCandidateRecord> findCandidates(
            long departmentId,
            ApplicantDepartmentDutyRule rule,
            LocalDateTime effectiveAt) {
        Objects.requireNonNull(rule, "rule");
        return findCandidates(departmentId, rule.dutyKey(), effectiveAt);
    }

    public List<ApproverCandidateRecord> findFixedDepartmentCandidates(
            long departmentId,
            FixedDepartmentDutyRule rule,
            LocalDateTime effectiveAt) {
        Objects.requireNonNull(rule, "rule");
        return findCandidates(departmentId, rule.dutyKey(), effectiveAt);
    }

    private List<ApproverCandidateRecord> findCandidates(
            long departmentId,
            String dutyKey,
            LocalDateTime effectiveAt) {
        if (departmentId <= 0) {
            throw new IllegalArgumentException("department id must be positive");
        }
        Objects.requireNonNull(effectiveAt, "effectiveAt");
        return List.copyOf(candidateRepository.findEffectiveAssignments(
                departmentId, dutyKey, effectiveAt));
    }
}
