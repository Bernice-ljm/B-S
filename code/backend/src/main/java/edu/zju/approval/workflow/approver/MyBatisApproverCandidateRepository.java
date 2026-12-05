package edu.zju.approval.workflow.approver;

import edu.zju.approval.user.UserMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
@Transactional(readOnly = true)
public class MyBatisApproverCandidateRepository implements ApproverCandidateRepository {
    private final ApproverCandidateMapper candidateMapper;
    private final UserMapper userMapper;

    public MyBatisApproverCandidateRepository(ApproverCandidateMapper candidateMapper,
                                              UserMapper userMapper) {
        this.candidateMapper = candidateMapper;
        this.userMapper = userMapper;
    }

    @Override
    public List<ApproverCandidateRecord> findEffectiveAssignments(
            long departmentId, String dutyKey, LocalDateTime effectiveAt) {
        if (departmentId <= 0 || dutyKey == null || dutyKey.isBlank() || dutyKey.length() > 64
                || effectiveAt == null) {
            throw new IllegalArgumentException("candidate query parameters are invalid");
        }
        return List.copyOf(candidateMapper.findEffectiveAssignments(
                departmentId, dutyKey, effectiveAt));
    }

    @Override
    public Optional<ApproverUserRecord> findUserById(long userId) {
        if (userId <= 0) {
            throw new IllegalArgumentException("user id must be positive");
        }
        return userMapper.findById(userId).map(user -> new ApproverUserRecord(
                user.id(), user.departmentId(), user.username(), user.fullName(), user.email(),
                ApproverUserStatus.valueOf(user.status())));
    }
}
