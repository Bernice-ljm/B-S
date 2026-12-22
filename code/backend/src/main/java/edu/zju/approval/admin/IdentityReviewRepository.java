package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.IDENTITY_REVIEW_NOT_FOUND;

import edu.zju.approval.auth.RegistrationRolePolicy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(
    name = "app.persistence.enabled",
    havingValue = "true",
    matchIfMissing = true
)
final class IdentityReviewRepository {

    private final JdbcTemplate jdbc;

    IdentityReviewRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    ReviewHint findHint(long requestId) {
        var rows = jdbc.query(
            "SELECT user_id,requested_department_id,reason FROM membership_requests " +
                "WHERE id=? AND request_type='DEPARTMENT_JOIN'",
            (rs, row) -> new ReviewHint(
                rs.getLong(1),
                rs.getLong(2),
                RegistrationRolePolicy.requestedRoleKey(rs.getString(3))
            ),
            requestId
        );
        if (rows.isEmpty()) {
            throw new AdminManagementException(
                IDENTITY_REVIEW_NOT_FOUND,
                "Identity review not found"
            );
        }
        return rows.getFirst();
    }

    LockedReview lock(long requestId) {
        return jdbc.queryForObject(
            "SELECT mr.status,u.status,d.status,u.authorization_version " +
                "FROM membership_requests mr JOIN users u ON u.id=mr.user_id " +
                "JOIN departments d ON d.id=mr.requested_department_id " +
                "WHERE mr.id=? FOR UPDATE",
            (rs, row) -> new LockedReview(
                rs.getString(1),
                rs.getString(2),
                rs.getString(3),
                rs.getLong(4)
            ),
            requestId
        );
    }

    record ReviewHint(long userId, long departmentId, String requestedRoleKey) {}

    record LockedReview(
        String status,
        String userStatus,
        String departmentStatus,
        long authorizationVersion
    ) {}
}
