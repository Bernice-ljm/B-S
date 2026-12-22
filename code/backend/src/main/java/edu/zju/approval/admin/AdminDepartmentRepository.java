package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.DEPARTMENT_IN_USE;
import static edu.zju.approval.admin.AdminManagementException.Reason.DEPARTMENT_NOT_FOUND;

import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(
    name = "app.persistence.enabled",
    havingValue = "true",
    matchIfMissing = true
)
final class AdminDepartmentRepository {

    private final JdbcTemplate jdbc;

    AdminDepartmentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    long create(String code, String name, Long parentId) {
        int changed = jdbc.update(
            "INSERT INTO departments(department_code,name,parent_id,status) VALUES(?,?,?,'ACTIVE')",
            code,
            name,
            parentId
        );
        if (changed != 1) {
            throw new AdminManagementException(
                AdminManagementException.Reason.PERSISTENCE_CONFLICT,
                "Department creation conflicted"
            );
        }
        return jdbc.queryForObject(
            "SELECT id FROM departments WHERE department_code=?",
            Long.class,
            code
        );
    }

    void update(long departmentId, String code, String name, Long parentId) {
        if (
            jdbc.update(
                "UPDATE departments SET department_code=?,name=?,parent_id=? WHERE id=?",
                code,
                name,
                parentId,
                departmentId
            ) != 1
        ) {
            throw new AdminManagementException(
                AdminManagementException.Reason.PERSISTENCE_CONFLICT,
                "Department update conflicted"
            );
        }
    }

    void changeStatus(long departmentId, String expected, String target) {
        if (
            jdbc.update(
                "UPDATE departments SET status=? WHERE id=? AND status=?",
                target,
                departmentId,
                expected
            ) != 1
        ) {
            throw new AdminManagementException(
                AdminManagementException.Reason.PERSISTENCE_CONFLICT,
                "Department state changed concurrently"
            );
        }
    }

    void lockAll(List<Long> ids) {
        var sorted = ids.stream().distinct().sorted().toList();
        if (sorted.isEmpty()) {
            return;
        }
        String marks = String.join(",", java.util.Collections.nCopies(sorted.size(), "?"));
        var found = jdbc.queryForList(
            "SELECT id FROM departments WHERE id IN (" + marks + ") ORDER BY id FOR UPDATE",
            Long.class,
            sorted.toArray()
        );
        if (found.size() != sorted.size()) {
            throw failure(DEPARTMENT_NOT_FOUND, "Department not found");
        }
    }

    void lock(long departmentId) {
        lockAll(List.of(departmentId));
    }

    Long parentHint(long departmentId) {
        var rows = jdbc.queryForList(
            "SELECT parent_id FROM departments WHERE id=?",
            Long.class,
            departmentId
        );
        if (rows.isEmpty()) {
            throw failure(DEPARTMENT_NOT_FOUND, "Department not found");
        }
        return rows.getFirst();
    }

    LockedDepartment findLocked(long departmentId) {
        var rows = jdbc.query(
            "SELECT department_code,name,parent_id,status FROM departments WHERE id=?",
            (rs, row) -> new LockedDepartment(
                rs.getString(1),
                rs.getString(2),
                (Long) rs.getObject(3),
                rs.getString(4)
            ),
            departmentId
        );
        if (rows.isEmpty()) {
            throw failure(DEPARTMENT_NOT_FOUND, "Department not found");
        }
        return rows.getFirst();
    }

    boolean codeExists(String code, Long excludedId) {
        if (excludedId == null) {
            return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM departments WHERE department_code=?)",
                Boolean.class,
                code
            ));
        }
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM departments WHERE department_code=? AND id<>?)",
            Boolean.class,
            code,
            excludedId
        ));
    }

    boolean wouldCreateCycle(long departmentId, long parentId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            """
            WITH RECURSIVE ancestors AS (
                    SELECT id,parent_id FROM departments WHERE id=?
                    UNION ALL
                    SELECT d.id,d.parent_id FROM departments d JOIN ancestors a ON d.id=a.parent_id
            )
            SELECT EXISTS(SELECT 1 FROM ancestors WHERE id=?)
            """,
            Boolean.class,
            parentId,
            departmentId
        ));
    }

    void verifyCanBeDisabled(long departmentId) {
        long users = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE department_id=?", Long.class, departmentId);
        long children = jdbc.queryForObject("SELECT COUNT(*) FROM departments WHERE parent_id=? AND status='ACTIVE'", Long.class, departmentId);
        long pendingRequests = jdbc.queryForObject("SELECT COUNT(*) FROM membership_requests WHERE requested_department_id=? AND status='PENDING'", Long.class, departmentId);
        long activeDuties = jdbc.queryForObject(
            "SELECT COUNT(*) FROM approval_positions WHERE department_id=? AND status='ACTIVE' " +
                "AND effective_from<=CURRENT_TIMESTAMP(3) " +
                "AND (effective_to IS NULL OR effective_to>CURRENT_TIMESTAMP(3))",
            Long.class,
            departmentId
        );
        if (users + children + pendingRequests + activeDuties > 0) {
            throw new AdminManagementException(
                DEPARTMENT_IN_USE,
                "Department still has active references",
                Map.of(
                    "assignedUsers", users,
                    "activeChildren", children,
                    "pendingMembershipRequests", pendingRequests,
                    "activeApprovalDuties", activeDuties
                )
            );
        }
    }

    record LockedDepartment(String code, String name, Long parentId, String status) {}

    private static AdminManagementException failure(
        AdminManagementException.Reason reason,
        String message
    ) {
        return new AdminManagementException(reason, message);
    }
}
