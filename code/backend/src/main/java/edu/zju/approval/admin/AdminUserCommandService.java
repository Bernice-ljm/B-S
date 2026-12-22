package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.*;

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
public class AdminUserCommandService {

  private final AdminCommandSupport support;

  public AdminUserCommandService(AdminCommandSupport support) {
    this.support = support;
  }

  @Transactional
  public AdminModels.UserView disable(
    long actorId,
    long userId,
    String reason,
    String key
  ) {
    if (actorId == userId) throw support.fail(
      SELF_ACCOUNT_STATE_CHANGE_FORBIDDEN,
      "Administrators cannot disable themselves"
    );
    support.lockRoles(List.of("SYSTEM_ADMIN"));
    support.lockUsers(actorId, userId);
    support.verifyAdmin(actorId);
    support.requireNonRootTarget(userId);
    if (support.hasRole(userId, "SYSTEM_ADMIN") && !support.isRootAdmin(actorId)) {
      throw support.fail(
        SYSTEM_ADMIN_GOVERNANCE_REQUIRED,
        "Only the highest administrator may disable a system administrator"
      );
    }
    var idem = support.claim(
      actorId,
      "USER_DISABLE",
      key,
      userId,
      support.hash("disable|" + userId + "|" + support.normalized(reason))
    );
    if (idem.replay()) return support.replay(idem, AdminModels.UserView.class);
    var target = support.lockedUser(userId);
    support.lockUserRoles(userId);
    if (!"ACTIVE".equals(target.status())) throw support.fail(
      USER_STATE_CONFLICT,
      "Only active users can be disabled"
    );
    boolean admin = support.hasRole(userId, "SYSTEM_ADMIN");
    if (admin && support.activeAdminCount() <= 1) throw support.fail(
      LAST_ACTIVE_ADMIN_REQUIRED,
      "The last active administrator cannot be removed"
    );
    support.ensureVersion(target.version());
    String operationId = UUID.randomUUID().toString();
    if (admin) {
      support.jdbc.update(
        "DELETE ur FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key='SYSTEM_ADMIN'",
        userId
      );
      support.audit(
        actorId,
        operationId,
        "ROLE_REVOKED",
        "USER_ROLE",
        userId,
        support.map("roleKey", "SYSTEM_ADMIN"),
        support.map(
          "roleKey",
          null,
          "authorizationVersion",
          target.version() + 1
        ),
        reason,
        idem.id(),
        key
      );
    }
    int changed = support.jdbc.update(
      "UPDATE users SET status='DISABLED',authorization_version=authorization_version+? WHERE id=? AND status='ACTIVE' AND authorization_version<?",
      admin ? 1 : 0,
      userId,
      Long.MAX_VALUE
    );
    if (changed != 1) throw support.fail(
      PERSISTENCE_CONFLICT,
      "User state changed concurrently"
    );
    support.audit(
      actorId,
      operationId,
      "USER_DISABLED",
      "USER",
      userId,
      support.map("status", "ACTIVE"),
      support.map("status", "DISABLED"),
      reason,
      idem.id(),
      key
    );
    var result = support.records.findUser(userId);
    support.complete(idem.id(), result);
    return result;
  }

  @Transactional
  public AdminModels.UserView restore(
    long actorId,
    long userId,
    String reason,
    String key
  ) {
    if (actorId == userId) throw support.fail(
      SELF_ACCOUNT_STATE_CHANGE_FORBIDDEN,
      "Administrators cannot restore themselves"
    );
    support.lockRoles(List.of("SYSTEM_ADMIN"));
    support.lockUsers(actorId, userId);
    support.verifyAdmin(actorId);
    support.requireNonRootTarget(userId);
    var idem = support.claim(
      actorId,
      "USER_RESTORE",
      key,
      userId,
      support.hash("restore|" + userId + "|" + support.normalized(reason))
    );
    if (idem.replay()) return support.replay(idem, AdminModels.UserView.class);
    var target = support.lockedUser(userId);
    if (!"DISABLED".equals(target.status())) throw support.fail(
      USER_STATE_CONFLICT,
      "Only disabled users can be restored"
    );
    if (
      target.departmentId() == null ||
      !support.activeDepartment(target.departmentId())
    ) throw support.fail(
      FORMAL_DEPARTMENT_UNAVAILABLE,
      "Formal department is unavailable"
    );
    support.lockUserRoles(userId);
    if (!support.hasRole(userId, "EMPLOYEE")) throw support.fail(
      BASE_ROLE_REQUIRED,
      "Employee role is required"
    );
    if (
      support.jdbc.update(
        "UPDATE users SET status='ACTIVE' WHERE id=? AND status='DISABLED'",
        userId
      ) != 1
    ) throw support.fail(
      PERSISTENCE_CONFLICT,
      "User state changed concurrently"
    );
    String operationId = UUID.randomUUID().toString();
    support.audit(
      actorId,
      operationId,
      "USER_RESTORED",
      "USER",
      userId,
      support.map("status", "DISABLED"),
      support.map("status", "ACTIVE"),
      reason,
      idem.id(),
      key
    );
    var result = support.records.findUser(userId);
    support.complete(idem.id(), result);
    return result;
  }

  @Transactional
  public AdminModels.UserView changeRole(
    long actorId,
    long userId,
    String roleKey,
    String reason,
    String key,
    boolean grant
  ) {
    if (actorId == userId) throw support.fail(
      SELF_ROLE_CHANGE_FORBIDDEN,
      "Administrators cannot change their own roles"
    );
    String normalizedRole = roleKey.trim().toUpperCase();
    if ("ROOT_ADMIN".equals(normalizedRole)) throw support.fail(
      ROOT_ADMIN_PROTECTED,
      "The highest approval role cannot be managed through ordinary administration"
    );
    support.lockRoles(List.of("SYSTEM_ADMIN", normalizedRole));
    support.lockUsers(actorId, userId);
    support.verifyAdmin(actorId);
    support.requireNonRootTarget(userId);
    if (
      "SYSTEM_ADMIN".equals(normalizedRole) &&
      !support.isRootAdmin(actorId)
    ) throw support.fail(
      SYSTEM_ADMIN_GOVERNANCE_REQUIRED,
      "Only the highest administrator may grant or revoke system administrators"
    );
    String operation = grant ? "ROLE_GRANT" : "ROLE_REVOKE";
    var idem = support.claim(
      actorId,
      operation,
      key,
      userId,
      support.hash(
        operation +
          "|" +
          userId +
          "|" +
          normalizedRole +
          "|" +
          support.normalized(reason)
      )
    );
    if (idem.replay()) return support.replay(idem, AdminModels.UserView.class);
    var target = support.lockedUser(userId);
    support.lockUserRoles(userId);
    if (!"ACTIVE".equals(target.status())) throw support.fail(
      TARGET_USER_NOT_ACTIVE,
      "Target user must be active"
    );
    var role = support.roleId(normalizedRole);
    if (!"ACTIVE".equals(role.status())) throw support.fail(
      ROLE_UNAVAILABLE,
      "Role is unavailable"
    );
    boolean present = support.hasRole(userId, normalizedRole);
    if (grant && present) throw support.fail(
      ROLE_ALREADY_GRANTED,
      "Role is already granted"
    );
    if (!grant && !present) throw support.fail(
      ROLE_NOT_GRANTED,
      "Role is not granted"
    );
    if (!grant && "EMPLOYEE".equals(normalizedRole)) throw support.fail(
      BASE_ROLE_REQUIRED,
      "Employee role cannot be revoked"
    );
    if (
      !grant &&
      "SYSTEM_ADMIN".equals(normalizedRole) &&
      support.activeAdminCount() <= 1
    ) throw support.fail(
      LAST_ACTIVE_ADMIN_REQUIRED,
      "The last active administrator cannot be removed"
    );
    support.ensureVersion(target.version());
    int changed = grant
      ? support.jdbc.update(
          "INSERT INTO user_roles(user_id,role_id,granted_by) VALUES(?,?,?)",
          userId,
          role.id(),
          actorId
        )
      : support.jdbc.update(
          "DELETE FROM user_roles WHERE user_id=? AND role_id=?",
          userId,
          role.id()
        );
    if (
      changed != 1 ||
      support.jdbc.update(
          "UPDATE users SET authorization_version=authorization_version+1 WHERE id=? AND authorization_version<?",
          userId,
          Long.MAX_VALUE
        ) !=
        1
    ) throw support.fail(PERSISTENCE_CONFLICT, "Role change conflicted");
    String operationId = UUID.randomUUID().toString();
    support.audit(
      actorId,
      operationId,
      grant ? "ROLE_GRANTED" : "ROLE_REVOKED",
      "USER_ROLE",
      userId,
      grant
        ? support.map("roleKey", null)
        : support.map("roleKey", normalizedRole),
      grant
        ? support.map(
            "roleKey",
            normalizedRole,
            "authorizationVersion",
            target.version() + 1
          )
        : support.map(
            "roleKey",
            null,
            "authorizationVersion",
            target.version() + 1
          ),
      reason,
      idem.id(),
      key
    );
    var result = support.records.findUser(userId);
    support.complete(idem.id(), result);
    return result;
  }
}
