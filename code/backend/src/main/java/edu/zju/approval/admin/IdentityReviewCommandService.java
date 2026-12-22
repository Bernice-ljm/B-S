package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.*;

import edu.zju.approval.auth.RegistrationRolePolicy;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(
    name = "app.persistence.enabled",
    havingValue = "true",
    matchIfMissing = true
)
public class IdentityReviewCommandService {

    private final AdminCommandSupport support;
    private final AdminDepartmentRepository departments;
    private final IdentityReviewPolicy reviewPolicy;
    private final IdentityReviewRepository reviews;

    public IdentityReviewCommandService(
        AdminCommandSupport support,
        AdminDepartmentRepository departments,
        IdentityReviewPolicy reviewPolicy,
        IdentityReviewRepository reviews
    ) {
        this.support = support;
        this.departments = departments;
        this.reviewPolicy = reviewPolicy;
        this.reviews = reviews;
    }

    @Transactional
    public AdminModels.ReviewView approve(
        long actorId,
        long requestId,
        String reason,
        String key
    ) {
        var hint = reviews.findHint(requestId);
        IdentityReviewPolicy.Scope scope = reviewPolicy.scopeFor(actorId);
        reviewPolicy.requireAccess(scope, hint.departmentId(), hint.requestedRoleKey());
        if (hint.userId() == actorId) throw support.fail(
            SELF_IDENTITY_REVIEW_FORBIDDEN,
            "Administrators cannot review themselves"
        );
        support.lockRoles(
            List.of("EMPLOYEE", scope.authorityRole(), hint.requestedRoleKey())
        );
        support.lockUsers(actorId, hint.userId());
        reviewPolicy.verifyAuthority(actorId, scope.authorityRole());
        String hash = support.hash("approve|" + requestId + "|" + support.normalized(reason));
        AdminCommandJournal.Entry idem = support.claim(
            actorId,
            "IDENTITY_APPROVE",
            key,
            requestId,
            hash
        );
        if (idem.replay()) return support.replay(idem, AdminModels.ReviewView.class);
        departments.lock(hint.departmentId());
        var locked = reviews.lock(requestId);
        support.lockUserRoles(hint.userId());
        if (!"PENDING".equals(locked.status())) throw support.fail(
            IDENTITY_REVIEW_ALREADY_PROCESSED,
            "Identity review is already processed"
        );
        if (!"PENDING_CONFIRMATION".equals(locked.userStatus())) throw support.fail(
            IDENTITY_REVIEW_STATE_CONFLICT,
            "User state conflicts with review"
        );
        if (!"ACTIVE".equals(locked.departmentStatus())) throw support.fail(
            DEPARTMENT_UNAVAILABLE,
            "Requested department is unavailable"
        );
        var requestedRole = support.roleId(hint.requestedRoleKey());
        if (!"ACTIVE".equals(requestedRole.status())) throw support.fail(
            ROLE_UNAVAILABLE,
            "Requested role is unavailable"
        );
        support.ensureVersion(locked.authorizationVersion());
        int a = support.jdbc.update(
            "UPDATE membership_requests SET status='APPROVED',reason=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PENDING'",
            reviewedReason(hint.requestedRoleKey(), reason),
            actorId,
            requestId
        );
        int u = support.jdbc.update(
            "UPDATE users SET status='ACTIVE',department_id=?,authorization_version=authorization_version+1 "
                + "WHERE id=? AND status='PENDING_CONFIRMATION' AND authorization_version<?",
            hint.departmentId(),
            hint.userId(),
            Long.MAX_VALUE
        );
        int r = support.jdbc.update(
            "INSERT INTO user_roles(user_id,role_id,granted_by) SELECT ?,id,? FROM roles WHERE role_key='EMPLOYEE'",
            hint.userId(),
            actorId
        );
        if (!"EMPLOYEE".equals(hint.requestedRoleKey())) {
            r += support.jdbc.update(
                "INSERT INTO user_roles(user_id,role_id,granted_by) VALUES(?,?,?)",
                hint.userId(),
                requestedRole.id(),
                actorId
            );
        }
        int expectedRoleChanges = "EMPLOYEE".equals(hint.requestedRoleKey()) ? 1 : 2;
        if (a != 1 || u != 1 || r != expectedRoleChanges) throw support.fail(
            PERSISTENCE_CONFLICT,
            "Identity approval conflicted"
        );
        String op = UUID.randomUUID().toString();
        support.audit(
            actorId,
            op,
            "MEMBERSHIP_APPROVED",
            "MEMBERSHIP_REQUEST",
            requestId,
            support.map("status", "PENDING"),
            support.map("status", "APPROVED"),
            reason,
            idem.id(),
            key
        );
        support.audit(
            actorId,
            op,
            "DEPARTMENT_ASSIGNED",
            "USER",
            hint.userId(),
            support.map("departmentId", null),
            support.map("departmentId", hint.departmentId()),
            reason,
            idem.id(),
            key
        );
        support.audit(
            actorId,
            op,
            "USER_ACTIVATED",
            "USER",
            hint.userId(),
            support.map("status", "PENDING_CONFIRMATION"),
            support.map("status", "ACTIVE"),
            reason,
            idem.id(),
            key
        );
        support.audit(
            actorId,
            op,
            "ROLE_GRANTED",
            "USER_ROLE",
            hint.userId(),
            support.map("roleKey", null),
            support.map(
                "roleKey",
                "EMPLOYEE",
                "authorizationVersion",
                locked.authorizationVersion() + 1
            ),
            reason,
            idem.id(),
            key
        );
        if (!"EMPLOYEE".equals(hint.requestedRoleKey())) {
            support.audit(
                actorId,
                op,
                "ROLE_GRANTED",
                "USER_ROLE",
                hint.userId(),
                support.map("roleKey", null),
                support.map(
                    "roleKey",
                    hint.requestedRoleKey(),
                    "authorizationVersion",
                    locked.authorizationVersion() + 1
                ),
                reason,
                idem.id(),
                key
            );
        }
        var result = support.records.findReview(requestId, false);
        support.complete(idem.id(), result);
        return result;
    }

    @Transactional
    public AdminModels.ReviewView reject(
        long actorId,
        long requestId,
        String reason,
        String key
    ) {
        var hint = reviews.findHint(requestId);
        IdentityReviewPolicy.Scope scope = reviewPolicy.scopeFor(actorId);
        reviewPolicy.requireAccess(scope, hint.departmentId(), hint.requestedRoleKey());
        if (hint.userId() == actorId) throw support.fail(
            SELF_IDENTITY_REVIEW_FORBIDDEN,
            "Administrators cannot review themselves"
        );
        support.lockRoles(List.of(scope.authorityRole()));
        support.lockUsers(actorId, hint.userId());
        reviewPolicy.verifyAuthority(actorId, scope.authorityRole());
        AdminCommandJournal.Entry idem = support.claim(
            actorId,
            "IDENTITY_REJECT",
            key,
            requestId,
            support.hash("reject|" + requestId + "|" + support.normalized(reason))
        );
        if (idem.replay()) return support.replay(idem, AdminModels.ReviewView.class);
        var locked = reviews.lock(requestId);
        if (!"PENDING".equals(locked.status())) throw support.fail(
            IDENTITY_REVIEW_ALREADY_PROCESSED,
            "Identity review is already processed"
        );
        if (!"PENDING_CONFIRMATION".equals(locked.userStatus())) throw support.fail(
            IDENTITY_REVIEW_STATE_CONFLICT,
            "User state conflicts with review"
        );
        if (
            support.jdbc.update(
                "UPDATE membership_requests SET status='REJECTED',reason=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PENDING'",
                reviewedReason(hint.requestedRoleKey(), reason),
                actorId,
                requestId
            ) !=
            1
        ) throw support.fail(PERSISTENCE_CONFLICT, "Identity rejection conflicted");
        String op = UUID.randomUUID().toString();
        support.audit(
            actorId,
            op,
            "MEMBERSHIP_REJECTED",
            "MEMBERSHIP_REQUEST",
            requestId,
            support.map("status", "PENDING"),
            support.map("status", "REJECTED"),
            reason,
            idem.id(),
            key
        );
        var result = support.records.findReview(requestId, false);
        support.complete(idem.id(), result);
        return result;
    }

    private static String reviewedReason(String roleKey, String reviewReason) {
        try {
            return RegistrationRolePolicy.reviewedReason(roleKey, reviewReason);
        } catch (IllegalArgumentException exception) {
            throw new AdminManagementException(INVALID_QUERY, exception.getMessage());
        }
    }
}

