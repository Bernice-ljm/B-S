package edu.zju.approval.workflow.approver;

import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.definition.DirectUserRule;
import edu.zju.approval.workflow.definition.DirectUsersRule;
import edu.zju.approval.workflow.definition.FixedDepartmentDutyRule;
import edu.zju.approval.organization.DepartmentRecord;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Raw lookup output. It deliberately does not represent a successful approver resolution. */
public sealed interface ApproverCandidateLookup
        permits ApproverCandidateLookup.DirectUser, ApproverCandidateLookup.DirectUsers, ApproverCandidateLookup.DepartmentDuty,
        ApproverCandidateLookup.FixedDepartmentDuty {

    record DirectUser(DirectUserRule rule, Optional<ApproverUserRecord> user)
            implements ApproverCandidateLookup {
        public DirectUser {
            Objects.requireNonNull(rule, "rule");
            Objects.requireNonNull(user, "user");
        }
    }

    record DirectUsers(DirectUsersRule rule, List<Optional<ApproverUserRecord>> users)
            implements ApproverCandidateLookup {
        public DirectUsers {
            Objects.requireNonNull(rule, "rule");
            users = List.copyOf(Objects.requireNonNull(users, "users"));
            if (users.size() != rule.userIds().size() || users.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("direct user lookup must preserve requested cardinality");
            }
        }
    }

    record DepartmentDuty(ApplicantDepartmentDutyRule rule,
                          List<ApproverCandidateRecord> candidates)
            implements ApproverCandidateLookup {
        public DepartmentDuty {
            Objects.requireNonNull(rule, "rule");
            candidates = List.copyOf(Objects.requireNonNull(candidates, "candidates"));
        }
    }

    record FixedDepartmentDuty(FixedDepartmentDutyRule rule,
                               Optional<DepartmentRecord> department,
                               List<ApproverCandidateRecord> candidates)
            implements ApproverCandidateLookup {
        public FixedDepartmentDuty {
            Objects.requireNonNull(rule, "rule");
            Objects.requireNonNull(department, "department");
            candidates = List.copyOf(Objects.requireNonNull(candidates, "candidates"));
            if (department.isEmpty() && !candidates.isEmpty()) {
                throw new IllegalArgumentException("missing fixed department cannot have candidates");
            }
        }
    }
}
