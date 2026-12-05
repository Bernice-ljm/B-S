package edu.zju.approval.workflow.approver;

import edu.zju.approval.workflow.definition.DirectUserRule;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;

/**
 * Resolves the user identity named by an already-validated DIRECT_USER rule.
 * Candidate eligibility remains the responsibility of a later policy layer.
 */
@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
@Transactional(readOnly = true)
public class DirectUserCandidateQuery {
    private final ApproverCandidateRepository candidateRepository;

    public DirectUserCandidateQuery(ApproverCandidateRepository candidateRepository) {
        this.candidateRepository = Objects.requireNonNull(candidateRepository, "candidateRepository");
    }

    public Optional<ApproverUserRecord> findSpecifiedUser(DirectUserRule rule) {
        Objects.requireNonNull(rule, "rule");
        return candidateRepository.findUserById(rule.userId());
    }
}
