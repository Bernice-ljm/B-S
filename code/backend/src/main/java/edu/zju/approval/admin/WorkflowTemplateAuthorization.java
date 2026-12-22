package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.USER_STATE_CONFLICT;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
    name = "app.persistence.enabled",
    havingValue = "true",
    matchIfMissing = true
)
final class WorkflowTemplateAuthorization {

    private static final String ACTIVE_ADMIN_COUNT_SQL =
        "SELECT COUNT(*) FROM users u " +
        "JOIN user_roles ur ON ur.user_id=u.id " +
        "JOIN roles r ON r.id=ur.role_id " +
        "WHERE u.id=? AND u.status='ACTIVE' " +
        "AND r.role_key='SYSTEM_ADMIN' AND r.status='ACTIVE'";

    private final JdbcTemplate jdbc;

    WorkflowTemplateAuthorization(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void verifyAdmin(long actorId) {
        Integer count = jdbc.queryForObject(
            ACTIVE_ADMIN_COUNT_SQL,
            Integer.class,
            actorId
        );
        if (count == null || count != 1) throw failure(
            "Administrator authority changed"
        );
    }

    void lockAdmin(long actorId) {
        jdbc
            .query(
                "SELECT id FROM roles WHERE role_key='SYSTEM_ADMIN' FOR UPDATE",
                (rs, row) -> rs.getLong(1)
            )
            .stream()
            .findFirst()
            .orElseThrow(() -> failure("System administrator role is unavailable"));
        verifyAdmin(actorId);
    }

    private static AdminManagementException failure(String message) {
        return new AdminManagementException(USER_STATE_CONFLICT, message);
    }
}
