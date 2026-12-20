package edu.zju.approval.workflow.approver;

import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.definition.DirectUserRule;
import edu.zju.approval.workflow.definition.DirectUsersRule;
import edu.zju.approval.workflow.definition.FixedDepartmentDutyRule;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * Performs type-safe candidate lookup only. A later policy implementation converts this raw
 * lookup into an {@link ApproverResolutionResult}.
 */
@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
@Transactional(readOnly = true)
public class ApproverRuleCandidateDispatcher {
    private final DirectUserCandidateQuery directUserQuery;
    private final DepartmentDutyCandidateQuery departmentDutyQuery;
    private final FixedDepartmentScopeQuery fixedDepartmentScopeQuery;

    public ApproverRuleCandidateDispatcher(DirectUserCandidateQuery directUserQuery,
                                           DepartmentDutyCandidateQuery departmentDutyQuery,
                                           FixedDepartmentScopeQuery fixedDepartmentScopeQuery) {
        this.directUserQuery = Objects.requireNonNull(directUserQuery, "directUserQuery");
        this.departmentDutyQuery = Objects.requireNonNull(departmentDutyQuery,
                "departmentDutyQuery");
        this.fixedDepartmentScopeQuery = Objects.requireNonNull(fixedDepartmentScopeQuery,
                "fixedDepartmentScopeQuery");
    }

    public ApproverCandidateLookup lookup(ApproverResolutionRequest request) {
        Objects.requireNonNull(request, "request");
        return switch (request.rule()) {
            case DirectUserRule rule -> new ApproverCandidateLookup.DirectUser(
                    rule, directUserQuery.findSpecifiedUser(rule));
            case DirectUsersRule rule -> new ApproverCandidateLookup.DirectUsers(rule,
                    rule.userIds().stream()
                            .map(userId -> directUserQuery.findSpecifiedUser(new DirectUserRule(userId)))
                            .toList());
            case ApplicantDepartmentDutyRule rule -> new ApproverCandidateLookup.DepartmentDuty(
                    rule, departmentDutyQuery.findCandidates(
                            request.applicantDepartmentId(), rule,
                            ApproverDatabaseTime.fromInstant(request.effectiveAt())));
            case FixedDepartmentDutyRule rule -> {
                var department = fixedDepartmentScopeQuery.findByCode(rule.departmentCode());
                var candidates = department.map(value -> departmentDutyQuery.findFixedDepartmentCandidates(
                        value.id(), rule, ApproverDatabaseTime.fromInstant(request.effectiveAt())))
                        .orElseGet(java.util.List::of);
                yield new ApproverCandidateLookup.FixedDepartmentDuty(rule, department, candidates);
            }
        };
    }
}
