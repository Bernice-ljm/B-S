package edu.zju.approval.workflow.approver;

import edu.zju.approval.organization.DepartmentMapper;
import edu.zju.approval.organization.DepartmentRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;

/** Resolves a fixed workflow scope through the stable department_code column. */
@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
@Transactional(readOnly = true)
public class FixedDepartmentScopeQuery {
    private final DepartmentMapper departmentMapper;

    public FixedDepartmentScopeQuery(DepartmentMapper departmentMapper) {
        this.departmentMapper = Objects.requireNonNull(departmentMapper, "departmentMapper");
    }

    public Optional<DepartmentRecord> findByCode(String departmentCode) {
        if (departmentCode == null || departmentCode.isBlank() || departmentCode.length() > 32) {
            throw new IllegalArgumentException("department code is invalid");
        }
        return departmentMapper.findByCode(departmentCode);
    }
}
