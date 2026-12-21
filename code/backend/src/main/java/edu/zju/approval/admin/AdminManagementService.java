package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.auth.RegistrationRolePolicy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(
  name = "app.persistence.enabled",
  havingValue = "true",
  matchIfMissing = true
)
public class AdminManagementService {

  private static final List<String> REVIEW_STATUSES = List.of(
    "PENDING",
    "APPROVED",
    "REJECTED"
  );
  static final String DEPARTMENT_SELECT =
    AdminRecordRepository.DEPARTMENT_SELECT;
  private final JdbcTemplate jdbc;
  private final AdminCommandJournal commandJournal;
  private final AdminRecordRepository records;
  private final AdminAuditRepository audits;
  private final IdentityReviewPolicy reviewPolicy;
  private final AdminDirectoryQueryService directoryQueries;

  public AdminManagementService(JdbcTemplate jdbc, ObjectMapper json) {
    this.jdbc = jdbc;
    this.commandJournal = new AdminCommandJournal(jdbc, json);
    this.records = new AdminRecordRepository(jdbc);
    this.audits = new AdminAuditRepository(jdbc, json);
    this.reviewPolicy = new IdentityReviewPolicy(jdbc);
    this.directoryQueries = new AdminDirectoryQueryService(jdbc, records);
  }

  @Transactional(readOnly = true)
  public AdminModels.PageView<AdminModels.ReviewView> listReviews(
    long actorId,
    String status,
    Long departmentId,
    String keyword,
    int page,
    int size
  ) {
    page(page, size);
    if (!REVIEW_STATUSES.contains(status)) throw fail(
      INVALID_QUERY,
      "Invalid review status"
    );
    IdentityReviewPolicy.Scope scope = reviewPolicy.scopeFor(actorId);
    String where = " WHERE mr.request_type='DEPARTMENT_JOIN' AND mr.status=?";
    List<Object> args = new ArrayList<>(List.of(status));
    where += scope.sql();
    args.addAll(scope.args());
    if (departmentId != null) {
      where += " AND mr.requested_department_id=?";
      args.add(departmentId);
    }
    if (keyword != null && !keyword.isBlank()) {
      where +=
        " AND (u.username LIKE ? OR u.full_name LIKE ? OR u.email LIKE ?)";
      String q = "%" + keyword.trim() + "%";
      args.add(q);
      args.add(q);
      args.add(q);
    }
    long total = jdbc.queryForObject(
      "SELECT COUNT(*) FROM membership_requests mr JOIN users u ON u.id=mr.user_id" +
        where,
      Long.class,
      args.toArray()
    );
    args.add(size);
    args.add((long) page * size);
    var items = jdbc.query(
      records.reviewSelect() +
        where +
        " ORDER BY mr.created_at DESC,mr.id DESC LIMIT ? OFFSET ?",
      records::mapReview,
      args.toArray()
    );
    return new AdminModels.PageView<>(items, page, size, total);
  }

  @Transactional(readOnly = true)
  public AdminModels.ReviewView review(long actorId, long requestId) {
    var result = records.findReview(requestId, false);
    reviewPolicy.requireAccess(
      reviewPolicy.scopeFor(actorId),
      result.requestedDepartment().id(),
      result.requestedRole().roleKey()
    );
    return result;
  }

  @Transactional(readOnly = true)
  public List<AdminModels.ReviewDepartmentGroup> reviewGroups(long actorId) {
    IdentityReviewPolicy.Scope scope = reviewPolicy.scopeFor(actorId);
    List<Object> args = new ArrayList<>(scope.args());
    String sql =
      "SELECT d.id,d.name,COUNT(*) FROM membership_requests mr " +
      "JOIN departments d ON d.id=mr.requested_department_id " +
      "WHERE mr.request_type='DEPARTMENT_JOIN' AND mr.status='PENDING'" +
      scope.sql() +
      " GROUP BY d.id,d.name ORDER BY d.name,d.id";
    var groups = new ArrayList<>(
      jdbc.query(
        sql,
        (rs, n) ->
          new AdminModels.ReviewDepartmentGroup(
            rs.getLong(1),
            rs.getString(2),
            rs.getLong(3),
            scope.kind() == IdentityReviewPolicy.Kind.ROOT
          ),
        args.toArray()
      )
    );
    return groups;
  }

  @Transactional(readOnly = true)
  public AdminModels.PageView<AdminModels.UserView> listUsers(
    String status,
    Long departmentId,
    String roleKey,
    String keyword,
    int page,
    int size
  ) {
    return directoryQueries.listUsers(
      status,
      departmentId,
      roleKey,
      keyword,
      page,
      size
    );
  }

  @Transactional(readOnly = true)
  public AdminModels.UserView user(long userId) {
    return directoryQueries.user(userId);
  }

  @Transactional(readOnly = true)
  public List<AdminModels.RoleView> roles() {
    return directoryQueries.roles();
  }

  @Transactional(readOnly = true)
  public AdminModels.PageView<
    AdminModels.ManagedDepartmentView
  > listDepartments(String status, String keyword, int page, int size) {
    return directoryQueries.listDepartments(status, keyword, page, size);
  }

  @Transactional
  public AdminModels.ManagedDepartmentView createDepartment(
    long actorId,
    String codeValue,
    String nameValue,
    Long parentId,
    String reason,
    String key
  ) {
    String code = departmentCode(codeValue);
    String name = departmentName(nameValue);
    lockRoles(List.of("SYSTEM_ADMIN"));
    lockUsers(actorId);
    verifyAdmin(actorId);
    AdminCommandJournal.Entry idem = claim(
      actorId,
      "DEPARTMENT_CREATE",
      key,
      parentId == null ? 0 : parentId,
      hash(
        "create-department|" +
          code +
          "|" +
          name +
          "|" +
          parentId +
          "|" +
          normalized(reason)
      )
    );
    if (idem.replay()) return replay(
      idem,
      AdminModels.ManagedDepartmentView.class
    );
    if (parentId != null) {
      lockDepartments(List.of(parentId));
      if (!"ACTIVE".equals(lockedDepartment(parentId).status)) {
        throw fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
      }
    }
    if (departmentCodeExists(code, null)) {
      throw fail(DEPARTMENT_CODE_CONFLICT, "Department code already exists");
    }
    if (
      jdbc.update(
        "INSERT INTO departments(department_code,name,parent_id,status) VALUES(?,?,?,'ACTIVE')",
        code,
        name,
        parentId
      ) !=
      1
    ) throw fail(PERSISTENCE_CONFLICT, "Department creation conflicted");
    long departmentId = jdbc.queryForObject(
      "SELECT id FROM departments WHERE department_code=?",
      Long.class,
      code
    );
    String operationId = UUID.randomUUID().toString();
    audit(
      actorId,
      operationId,
      "DEPARTMENT_CREATED",
      "DEPARTMENT",
      departmentId,
      Map.of(),
      map(
        "departmentCode",
        code,
        "name",
        name,
        "parentId",
        parentId,
        "status",
        "ACTIVE"
      ),
      reason,
      idem.id(),
      key
    );
    var result = records.findDepartment(departmentId);
    complete(idem.id(), result);
    return result;
  }

  @Transactional
  public AdminModels.ManagedDepartmentView updateDepartment(
    long actorId,
    long departmentId,
    String codeValue,
    String nameValue,
    Long parentId,
    String reason,
    String key
  ) {
    String code = departmentCode(codeValue);
    String name = departmentName(nameValue);
    Long hintedParent = departmentParentHint(departmentId);
    lockRoles(List.of("SYSTEM_ADMIN"));
    lockUsers(actorId);
    verifyAdmin(actorId);
    AdminCommandJournal.Entry idem = claim(
      actorId,
      "DEPARTMENT_UPDATE",
      key,
      departmentId,
      hash(
        "update-department|" +
          departmentId +
          "|" +
          code +
          "|" +
          name +
          "|" +
          parentId +
          "|" +
          normalized(reason)
      )
    );
    if (idem.replay()) return replay(
      idem,
      AdminModels.ManagedDepartmentView.class
    );
    List<Long> ids = new ArrayList<>();
    ids.add(departmentId);
    if (hintedParent != null) ids.add(hintedParent);
    if (parentId != null) ids.add(parentId);
    lockDepartments(ids);
    var current = lockedDepartment(departmentId);
    if (!java.util.Objects.equals(current.parentId, hintedParent)) {
      throw fail(
        DEPARTMENT_HIERARCHY_CONFLICT,
        "Department parent changed concurrently"
      );
    }
    if (parentId != null) {
      if (parentId == departmentId) throw fail(
        DEPARTMENT_HIERARCHY_CONFLICT,
        "Department cannot be its own parent"
      );
      if (!"ACTIVE".equals(lockedDepartment(parentId).status)) {
        throw fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
      }
      if (wouldCreateDepartmentCycle(departmentId, parentId)) {
        throw fail(
          DEPARTMENT_HIERARCHY_CONFLICT,
          "Department hierarchy would contain a cycle"
        );
      }
    }
    if (departmentCodeExists(code, departmentId)) {
      throw fail(DEPARTMENT_CODE_CONFLICT, "Department code already exists");
    }
    if (
      jdbc.update(
        "UPDATE departments SET department_code=?,name=?,parent_id=? WHERE id=?",
        code,
        name,
        parentId,
        departmentId
      ) !=
      1
    ) {
      throw fail(PERSISTENCE_CONFLICT, "Department update conflicted");
    }
    String operationId = UUID.randomUUID().toString();
    audit(
      actorId,
      operationId,
      "DEPARTMENT_UPDATED",
      "DEPARTMENT",
      departmentId,
      map(
        "departmentCode",
        current.code,
        "name",
        current.name,
        "parentId",
        current.parentId,
        "status",
        current.status
      ),
      map(
        "departmentCode",
        code,
        "name",
        name,
        "parentId",
        parentId,
        "status",
        current.status
      ),
      reason,
      idem.id(),
      key
    );
    var result = records.findDepartment(departmentId);
    complete(idem.id(), result);
    return result;
  }

  @Transactional
  public AdminModels.ManagedDepartmentView setDepartmentEnabled(
    long actorId,
    long departmentId,
    boolean enabled,
    String reason,
    String key
  ) {
    Long hintedParent = departmentParentHint(departmentId);
    lockRoles(List.of("SYSTEM_ADMIN"));
    lockUsers(actorId);
    verifyAdmin(actorId);
    String operation = enabled ? "DEPARTMENT_ENABLE" : "DEPARTMENT_DISABLE";
    AdminCommandJournal.Entry idem = claim(
      actorId,
      operation,
      key,
      departmentId,
      hash(operation + "|" + departmentId + "|" + normalized(reason))
    );
    if (idem.replay()) return replay(
      idem,
      AdminModels.ManagedDepartmentView.class
    );
    List<Long> ids = new ArrayList<>();
    ids.add(departmentId);
    if (hintedParent != null) ids.add(hintedParent);
    lockDepartments(ids);
    var current = lockedDepartment(departmentId);
    if (!java.util.Objects.equals(current.parentId, hintedParent)) {
      throw fail(
        DEPARTMENT_HIERARCHY_CONFLICT,
        "Department parent changed concurrently"
      );
    }
    String expected = enabled ? "DISABLED" : "ACTIVE";
    String target = enabled ? "ACTIVE" : "DISABLED";
    if (!expected.equals(current.status)) {
      throw fail(
        DEPARTMENT_STATE_CONFLICT,
        "Department state does not allow this operation"
      );
    }
    if (enabled && current.parentId != null) {
      if (!"ACTIVE".equals(lockedDepartment(current.parentId).status)) {
        throw fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
      }
    }
    if (!enabled) verifyDepartmentCanBeDisabled(departmentId);
    if (
      jdbc.update(
        "UPDATE departments SET status=? WHERE id=? AND status=?",
        target,
        departmentId,
        expected
      ) !=
      1
    ) {
      throw fail(PERSISTENCE_CONFLICT, "Department state changed concurrently");
    }
    String operationId = UUID.randomUUID().toString();
    audit(
      actorId,
      operationId,
      enabled ? "DEPARTMENT_ENABLED" : "DEPARTMENT_DISABLED",
      "DEPARTMENT",
      departmentId,
      map("status", expected),
      map("status", target),
      reason,
      idem.id(),
      key
    );
    var result = records.findDepartment(departmentId);
    complete(idem.id(), result);
    return result;
  }

  @Transactional
  public AdminModels.ReviewView approve(
    long actorId,
    long requestId,
    String reason,
    String key
  ) {
    var hint = reviewHint(requestId);
    IdentityReviewPolicy.Scope scope = reviewPolicy.scopeFor(actorId);
    reviewPolicy.requireAccess(scope, hint.departmentId, hint.requestedRoleKey);
    if (hint.userId == actorId) throw fail(
      SELF_IDENTITY_REVIEW_FORBIDDEN,
      "Administrators cannot review themselves"
    );
    lockRoles(
      List.of("EMPLOYEE", scope.authorityRole(), hint.requestedRoleKey)
    );
    lockUsers(actorId, hint.userId);
    reviewPolicy.verifyAuthority(actorId, scope.authorityRole());
    String hash = hash("approve|" + requestId + "|" + normalized(reason));
    AdminCommandJournal.Entry idem = claim(
      actorId,
      "IDENTITY_APPROVE",
      key,
      requestId,
      hash
    );
    if (idem.replay()) return replay(idem, AdminModels.ReviewView.class);
    lockDepartment(hint.departmentId);
    var locked = lockReview(requestId);
    lockUserRoles(hint.userId);
    if (!"PENDING".equals(locked.status)) throw fail(
      IDENTITY_REVIEW_ALREADY_PROCESSED,
      "Identity review is already processed"
    );
    if (!"PENDING_CONFIRMATION".equals(locked.userStatus)) throw fail(
      IDENTITY_REVIEW_STATE_CONFLICT,
      "User state conflicts with review"
    );
    if (!"ACTIVE".equals(locked.departmentStatus)) throw fail(
      DEPARTMENT_UNAVAILABLE,
      "Requested department is unavailable"
    );
    Role requestedRole = roleId(hint.requestedRoleKey);
    if (!"ACTIVE".equals(requestedRole.status)) throw fail(
      ROLE_UNAVAILABLE,
      "Requested role is unavailable"
    );
    ensureVersion(locked.authorizationVersion);
    int a = jdbc.update(
      "UPDATE membership_requests SET status='APPROVED',reason=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PENDING'",
      storedReviewReason(hint.requestedRoleKey, reason),
      actorId,
      requestId
    );
    int u = jdbc.update(
      "UPDATE users SET status='ACTIVE',department_id=?,authorization_version=authorization_version+1 WHERE id=? AND status='PENDING_CONFIRMATION' AND authorization_version<?",
      hint.departmentId,
      hint.userId,
      Long.MAX_VALUE
    );
    int r = jdbc.update(
      "INSERT INTO user_roles(user_id,role_id,granted_by) SELECT ?,id,? FROM roles WHERE role_key='EMPLOYEE'",
      hint.userId,
      actorId
    );
    if (!"EMPLOYEE".equals(hint.requestedRoleKey)) {
      r += jdbc.update(
        "INSERT INTO user_roles(user_id,role_id,granted_by) VALUES(?,?,?)",
        hint.userId,
        requestedRole.id,
        actorId
      );
    }
    int expectedRoleChanges = "EMPLOYEE".equals(hint.requestedRoleKey) ? 1 : 2;
    if (a != 1 || u != 1 || r != expectedRoleChanges) throw fail(
      PERSISTENCE_CONFLICT,
      "Identity approval conflicted"
    );
    String op = UUID.randomUUID().toString();
    audit(
      actorId,
      op,
      "MEMBERSHIP_APPROVED",
      "MEMBERSHIP_REQUEST",
      requestId,
      map("status", "PENDING"),
      map("status", "APPROVED"),
      reason,
      idem.id(),
      key
    );
    audit(
      actorId,
      op,
      "DEPARTMENT_ASSIGNED",
      "USER",
      hint.userId,
      map("departmentId", null),
      map("departmentId", hint.departmentId),
      reason,
      idem.id(),
      key
    );
    audit(
      actorId,
      op,
      "USER_ACTIVATED",
      "USER",
      hint.userId,
      map("status", "PENDING_CONFIRMATION"),
      map("status", "ACTIVE"),
      reason,
      idem.id(),
      key
    );
    audit(
      actorId,
      op,
      "ROLE_GRANTED",
      "USER_ROLE",
      hint.userId,
      map("roleKey", null),
      map(
        "roleKey",
        "EMPLOYEE",
        "authorizationVersion",
        locked.authorizationVersion + 1
      ),
      reason,
      idem.id(),
      key
    );
    if (!"EMPLOYEE".equals(hint.requestedRoleKey)) {
      audit(
        actorId,
        op,
        "ROLE_GRANTED",
        "USER_ROLE",
        hint.userId,
        map("roleKey", null),
        map(
          "roleKey",
          hint.requestedRoleKey,
          "authorizationVersion",
          locked.authorizationVersion + 1
        ),
        reason,
        idem.id(),
        key
      );
    }
    var result = records.findReview(requestId, false);
    complete(idem.id(), result);
    return result;
  }

  @Transactional
  public AdminModels.ReviewView reject(
    long actorId,
    long requestId,
    String reason,
    String key
  ) {
    var hint = reviewHint(requestId);
    IdentityReviewPolicy.Scope scope = reviewPolicy.scopeFor(actorId);
    reviewPolicy.requireAccess(scope, hint.departmentId, hint.requestedRoleKey);
    if (hint.userId == actorId) throw fail(
      SELF_IDENTITY_REVIEW_FORBIDDEN,
      "Administrators cannot review themselves"
    );
    lockRoles(List.of(scope.authorityRole()));
    lockUsers(actorId, hint.userId);
    reviewPolicy.verifyAuthority(actorId, scope.authorityRole());
    AdminCommandJournal.Entry idem = claim(
      actorId,
      "IDENTITY_REJECT",
      key,
      requestId,
      hash("reject|" + requestId + "|" + normalized(reason))
    );
    if (idem.replay()) return replay(idem, AdminModels.ReviewView.class);
    var locked = lockReview(requestId);
    if (!"PENDING".equals(locked.status)) throw fail(
      IDENTITY_REVIEW_ALREADY_PROCESSED,
      "Identity review is already processed"
    );
    if (!"PENDING_CONFIRMATION".equals(locked.userStatus)) throw fail(
      IDENTITY_REVIEW_STATE_CONFLICT,
      "User state conflicts with review"
    );
    if (
      jdbc.update(
        "UPDATE membership_requests SET status='REJECTED',reason=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PENDING'",
        storedReviewReason(hint.requestedRoleKey, reason),
        actorId,
        requestId
      ) !=
      1
    ) throw fail(PERSISTENCE_CONFLICT, "Identity rejection conflicted");
    String op = UUID.randomUUID().toString();
    audit(
      actorId,
      op,
      "MEMBERSHIP_REJECTED",
      "MEMBERSHIP_REQUEST",
      requestId,
      map("status", "PENDING"),
      map("status", "REJECTED"),
      reason,
      idem.id(),
      key
    );
    var result = records.findReview(requestId, false);
    complete(idem.id(), result);
    return result;
  }

  @Transactional
  public AdminModels.UserView disable(
    long actorId,
    long userId,
    String reason,
    String key
  ) {
    if (actorId == userId) throw fail(
      SELF_ACCOUNT_STATE_CHANGE_FORBIDDEN,
      "Administrators cannot disable themselves"
    );
    lockRoles(List.of("SYSTEM_ADMIN"));
    lockUsers(actorId, userId);
    verifyAdmin(actorId);
    requireNonRootTarget(userId);
    AdminCommandJournal.Entry idem = claim(
      actorId,
      "USER_DISABLE",
      key,
      userId,
      hash("disable|" + userId + "|" + normalized(reason))
    );
    if (idem.replay()) return replay(idem, AdminModels.UserView.class);
    var target = lockedUser(userId);
    lockUserRoles(userId);
    if (!"ACTIVE".equals(target.status)) throw fail(
      USER_STATE_CONFLICT,
      "Only active users can be disabled"
    );
    boolean admin = hasRole(userId, "SYSTEM_ADMIN");
    if (admin && activeAdminCount() <= 1) throw fail(
      LAST_ACTIVE_ADMIN_REQUIRED,
      "The last active administrator cannot be removed"
    );
    ensureVersion(target.version);
    String op = UUID.randomUUID().toString();
    if (admin) {
      jdbc.update(
        "DELETE ur FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key='SYSTEM_ADMIN'",
        userId
      );
      audit(
        actorId,
        op,
        "ROLE_REVOKED",
        "USER_ROLE",
        userId,
        map("roleKey", "SYSTEM_ADMIN"),
        map("roleKey", null, "authorizationVersion", target.version + 1),
        reason,
        idem.id(),
        key
      );
    }
    int changed = jdbc.update(
      "UPDATE users SET status='DISABLED',authorization_version=authorization_version+? WHERE id=? AND status='ACTIVE' AND authorization_version<?",
      admin ? 1 : 0,
      userId,
      Long.MAX_VALUE
    );
    if (changed != 1) throw fail(
      PERSISTENCE_CONFLICT,
      "User state changed concurrently"
    );
    audit(
      actorId,
      op,
      "USER_DISABLED",
      "USER",
      userId,
      map("status", "ACTIVE"),
      map("status", "DISABLED"),
      reason,
      idem.id(),
      key
    );
    var result = records.findUser(userId);
    complete(idem.id(), result);
    return result;
  }

  @Transactional
  public AdminModels.UserView restore(
    long actorId,
    long userId,
    String reason,
    String key
  ) {
    if (actorId == userId) throw fail(
      SELF_ACCOUNT_STATE_CHANGE_FORBIDDEN,
      "Administrators cannot restore themselves"
    );
    lockRoles(List.of("SYSTEM_ADMIN"));
    lockUsers(actorId, userId);
    verifyAdmin(actorId);
    requireNonRootTarget(userId);
    AdminCommandJournal.Entry idem = claim(
      actorId,
      "USER_RESTORE",
      key,
      userId,
      hash("restore|" + userId + "|" + normalized(reason))
    );
    if (idem.replay()) return replay(idem, AdminModels.UserView.class);
    var target = lockedUser(userId);
    if (!"DISABLED".equals(target.status)) throw fail(
      USER_STATE_CONFLICT,
      "Only disabled users can be restored"
    );
    if (
      target.departmentId == null || !activeDepartment(target.departmentId)
    ) throw fail(
      FORMAL_DEPARTMENT_UNAVAILABLE,
      "Formal department is unavailable"
    );
    lockUserRoles(userId);
    if (!hasRole(userId, "EMPLOYEE")) throw fail(
      BASE_ROLE_REQUIRED,
      "Employee role is required"
    );
    if (
      jdbc.update(
        "UPDATE users SET status='ACTIVE' WHERE id=? AND status='DISABLED'",
        userId
      ) !=
      1
    ) throw fail(PERSISTENCE_CONFLICT, "User state changed concurrently");
    String op = UUID.randomUUID().toString();
    audit(
      actorId,
      op,
      "USER_RESTORED",
      "USER",
      userId,
      map("status", "DISABLED"),
      map("status", "ACTIVE"),
      reason,
      idem.id(),
      key
    );
    var result = records.findUser(userId);
    complete(idem.id(), result);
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
    if (actorId == userId) throw fail(
      SELF_ROLE_CHANGE_FORBIDDEN,
      "Administrators cannot change their own roles"
    );
    String normalizedRole = roleKey.trim().toUpperCase();
    if ("ROOT_ADMIN".equals(normalizedRole)) throw fail(
      ROOT_ADMIN_PROTECTED,
      "The highest approval role cannot be managed through ordinary administration"
    );
    lockRoles(List.of("SYSTEM_ADMIN", normalizedRole));
    lockUsers(actorId, userId);
    verifyAdmin(actorId);
    requireNonRootTarget(userId);
    String operation = grant ? "ROLE_GRANT" : "ROLE_REVOKE";
    AdminCommandJournal.Entry idem = claim(
      actorId,
      operation,
      key,
      userId,
      hash(
        operation +
          "|" +
          userId +
          "|" +
          normalizedRole +
          "|" +
          normalized(reason)
      )
    );
    if (idem.replay()) return replay(idem, AdminModels.UserView.class);
    var target = lockedUser(userId);
    lockUserRoles(userId);
    if (!"ACTIVE".equals(target.status)) throw fail(
      TARGET_USER_NOT_ACTIVE,
      "Target user must be active"
    );
    var role = roleId(normalizedRole);
    if (!"ACTIVE".equals(role.status)) throw fail(
      ROLE_UNAVAILABLE,
      "Role is unavailable"
    );
    boolean present = hasRole(userId, normalizedRole);
    if (grant && present) throw fail(
      ROLE_ALREADY_GRANTED,
      "Role is already granted"
    );
    if (!grant && !present) throw fail(ROLE_NOT_GRANTED, "Role is not granted");
    if (!grant && "EMPLOYEE".equals(normalizedRole)) throw fail(
      BASE_ROLE_REQUIRED,
      "Employee role cannot be revoked"
    );
    if (
      !grant && "SYSTEM_ADMIN".equals(normalizedRole) && activeAdminCount() <= 1
    ) throw fail(
      LAST_ACTIVE_ADMIN_REQUIRED,
      "The last active administrator cannot be removed"
    );
    ensureVersion(target.version);
    int changed = grant
      ? jdbc.update(
          "INSERT INTO user_roles(user_id,role_id,granted_by) VALUES(?,?,?)",
          userId,
          role.id,
          actorId
        )
      : jdbc.update(
          "DELETE FROM user_roles WHERE user_id=? AND role_id=?",
          userId,
          role.id
        );
    if (
      changed != 1 ||
      jdbc.update(
        "UPDATE users SET authorization_version=authorization_version+1 WHERE id=? AND authorization_version<?",
        userId,
        Long.MAX_VALUE
      ) !=
      1
    ) throw fail(PERSISTENCE_CONFLICT, "Role change conflicted");
    String op = UUID.randomUUID().toString();
    audit(
      actorId,
      op,
      grant ? "ROLE_GRANTED" : "ROLE_REVOKED",
      "USER_ROLE",
      userId,
      grant ? map("roleKey", null) : map("roleKey", normalizedRole),
      grant
        ? map(
            "roleKey",
            normalizedRole,
            "authorizationVersion",
            target.version + 1
          )
        : map("roleKey", null, "authorizationVersion", target.version + 1),
      reason,
      idem.id(),
      key
    );
    var result = records.findUser(userId);
    complete(idem.id(), result);
    return result;
  }

  @Transactional(readOnly = true)
  public AdminModels.PageView<AdminModels.AuditView> audits(
    String operationId,
    String targetType,
    Long targetId,
    String action,
    Long actorId,
    int page,
    int size
  ) {
    page(page, size);
    return audits.findPage(
      operationId,
      targetType,
      targetId,
      action,
      actorId,
      page,
      size
    );
  }

  private void page(int page, int size) {
    if (page < 0 || size < 1 || size > 100) throw fail(
      INVALID_QUERY,
      "Page or size is invalid"
    );
  }

  private ReviewHint reviewHint(long id) {
    var rows = jdbc.query(
      "SELECT user_id,requested_department_id,reason FROM membership_requests WHERE id=? AND request_type='DEPARTMENT_JOIN'",
      (rs, n) ->
        new ReviewHint(
          rs.getLong(1),
          rs.getLong(2),
          RegistrationRolePolicy.requestedRoleKey(rs.getString(3))
        ),
      id
    );
    if (rows.isEmpty()) throw fail(
      IDENTITY_REVIEW_NOT_FOUND,
      "Identity review not found"
    );
    return rows.getFirst();
  }

  private LockedReview lockReview(long id) {
    return jdbc.queryForObject(
      "SELECT mr.status,u.status,d.status,u.authorization_version " +
        "FROM membership_requests mr JOIN users u ON u.id=mr.user_id " +
        "JOIN departments d ON d.id=mr.requested_department_id " +
        "WHERE mr.id=? FOR UPDATE",
      (rs, n) ->
        new LockedReview(
          rs.getString(1),
          rs.getString(2),
          rs.getString(3),
          rs.getLong(4)
        ),
      id
    );
  }

  private void lockRoles(List<String> keys) {
    var sorted = keys.stream().distinct().sorted().toList();
    String marks = String.join(
      ",",
      java.util.Collections.nCopies(sorted.size(), "?")
    );
    var found = jdbc.queryForList(
      "SELECT role_key FROM roles WHERE role_key IN (" +
        marks +
        ") ORDER BY role_key FOR UPDATE",
      String.class,
      sorted.toArray()
    );
    if (found.size() != sorted.size()) throw fail(
      ROLE_NOT_FOUND,
      "Role not found"
    );
  }

  private void lockUsers(long... ids) {
    var sorted = java.util.Arrays.stream(ids)
      .distinct()
      .sorted()
      .boxed()
      .toList();
    String marks = String.join(
      ",",
      java.util.Collections.nCopies(sorted.size(), "?")
    );
    var found = jdbc.queryForList(
      "SELECT id FROM users WHERE id IN (" + marks + ") ORDER BY id FOR UPDATE",
      Long.class,
      sorted.toArray()
    );
    if (found.size() != sorted.size()) throw fail(
      USER_NOT_FOUND,
      "User not found"
    );
  }

  private void verifyAdmin(long actorId) {
    Integer count = jdbc.queryForObject(
      "SELECT COUNT(*) FROM users u " +
        "JOIN user_roles ur ON ur.user_id=u.id " +
        "JOIN roles r ON r.id=ur.role_id " +
        "WHERE u.id=? AND u.status='ACTIVE' " +
        "AND r.role_key='SYSTEM_ADMIN' AND r.status='ACTIVE'",
      Integer.class,
      actorId
    );
    if (count == null || count != 1) throw fail(
      USER_STATE_CONFLICT,
      "Administrator authority changed"
    );
  }

  private AdminCommandJournal.Entry claim(
    long actor,
    String operation,
    String key,
    long resource,
    String requestHash
  ) {
    return commandJournal.claim(actor, operation, key, resource, requestHash);
  }

  private <T> T replay(AdminCommandJournal.Entry entry, Class<T> type) {
    return commandJournal.replay(entry, type);
  }

  private void complete(long id, Object result) {
    commandJournal.complete(id, result);
  }

  private void audit(
    long actor,
    String operationId,
    String action,
    String targetType,
    long targetId,
    Map<String, Object> before,
    Map<String, Object> after,
    String reason,
    long idempotencyId,
    String key
  ) {
    commandJournal.audit(
      actor,
      operationId,
      action,
      targetType,
      targetId,
      before,
      after,
      reason,
      idempotencyId,
      key
    );
  }

  private void lockDepartment(long id) {
    jdbc.queryForObject(
      "SELECT id FROM departments WHERE id=? FOR UPDATE",
      Long.class,
      id
    );
  }

  private void lockDepartments(List<Long> ids) {
    var sorted = ids.stream().distinct().sorted().toList();
    if (sorted.isEmpty()) return;
    String marks = String.join(
      ",",
      java.util.Collections.nCopies(sorted.size(), "?")
    );
    var found = jdbc.queryForList(
      "SELECT id FROM departments WHERE id IN (" +
        marks +
        ") ORDER BY id FOR UPDATE",
      Long.class,
      sorted.toArray()
    );
    if (found.size() != sorted.size()) throw fail(
      DEPARTMENT_NOT_FOUND,
      "Department not found"
    );
  }

  private Long departmentParentHint(long id) {
    var rows = jdbc.queryForList(
      "SELECT parent_id FROM departments WHERE id=?",
      Long.class,
      id
    );
    if (rows.isEmpty()) throw fail(
      DEPARTMENT_NOT_FOUND,
      "Department not found"
    );
    return rows.getFirst();
  }

  private LockedDepartment lockedDepartment(long id) {
    var rows = jdbc.query(
      "SELECT department_code,name,parent_id,status FROM departments WHERE id=?",
      (rs, n) ->
        new LockedDepartment(
          rs.getString(1),
          rs.getString(2),
          (Long) rs.getObject(3),
          rs.getString(4)
        ),
      id
    );
    if (rows.isEmpty()) throw fail(
      DEPARTMENT_NOT_FOUND,
      "Department not found"
    );
    return rows.getFirst();
  }

  private boolean departmentCodeExists(String code, Long excludedId) {
    if (excludedId == null) {
      return Boolean.TRUE.equals(
        jdbc.queryForObject(
          "SELECT EXISTS(SELECT 1 FROM departments WHERE department_code=?)",
          Boolean.class,
          code
        )
      );
    }
    return Boolean.TRUE.equals(
      jdbc.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM departments WHERE department_code=? AND id<>?)",
        Boolean.class,
        code,
        excludedId
      )
    );
  }

  private boolean wouldCreateDepartmentCycle(long departmentId, long parentId) {
    return Boolean.TRUE.equals(
      jdbc.queryForObject(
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
      )
    );
  }

  private void verifyDepartmentCanBeDisabled(long id) {
    long users = jdbc.queryForObject(
      "SELECT COUNT(*) FROM users WHERE department_id=?",
      Long.class,
      id
    );
    long children = jdbc.queryForObject(
      "SELECT COUNT(*) FROM departments WHERE parent_id=? AND status='ACTIVE'",
      Long.class,
      id
    );
    long pendingRequests = jdbc.queryForObject(
      """
      SELECT COUNT(*) FROM membership_requests
       WHERE requested_department_id=? AND status='PENDING'
      """,
      Long.class,
      id
    );
    long activeDuties = jdbc.queryForObject(
      """
      SELECT COUNT(*) FROM approval_positions
       WHERE department_id=? AND status='ACTIVE'
         AND effective_from<=CURRENT_TIMESTAMP(3)
         AND (effective_to IS NULL OR effective_to>CURRENT_TIMESTAMP(3))
      """,
      Long.class,
      id
    );
    if (users + children + pendingRequests + activeDuties > 0) {
      throw new AdminManagementException(
        DEPARTMENT_IN_USE,
        "Department still has active references",
        map(
          "assignedUsers",
          users,
          "activeChildren",
          children,
          "pendingMembershipRequests",
          pendingRequests,
          "activeApprovalDuties",
          activeDuties
        )
      );
    }
  }

  private boolean activeDepartment(long id) {
    return Boolean.TRUE.equals(
      jdbc.queryForObject(
        "SELECT status='ACTIVE' FROM departments WHERE id=? FOR UPDATE",
        Boolean.class,
        id
      )
    );
  }

  private void lockUserRoles(long id) {
    jdbc.queryForList(
      "SELECT role_id FROM user_roles WHERE user_id=? ORDER BY user_id,role_id FOR UPDATE",
      Long.class,
      id
    );
  }

  private boolean hasRole(long id, String role) {
    return Boolean.TRUE.equals(
      jdbc.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key=?)",
        Boolean.class,
        id,
        role
      )
    );
  }

  private void requireNonRootTarget(long userId) {
    if (hasRole(userId, "ROOT_ADMIN")) throw fail(
      ROOT_ADMIN_PROTECTED,
      "The highest approval account is protected from ordinary administration"
    );
  }

  private long activeAdminCount() {
    return jdbc.queryForObject(
      "SELECT COUNT(*) FROM users u " +
        "JOIN user_roles ur ON ur.user_id=u.id " +
        "JOIN roles r ON r.id=ur.role_id " +
        "WHERE u.status='ACTIVE' AND r.role_key='SYSTEM_ADMIN' " +
        "AND r.status='ACTIVE'",
      Long.class
    );
  }

  private LockedUser lockedUser(long id) {
    return jdbc.queryForObject(
      "SELECT status,department_id,authorization_version FROM users WHERE id=?",
      (rs, n) ->
        new LockedUser(rs.getString(1), (Long) rs.getObject(2), rs.getLong(3)),
      id
    );
  }

  private Role roleId(String key) {
    var rows = jdbc.query(
      "SELECT id,status FROM roles WHERE role_key=?",
      (rs, n) -> new Role(rs.getLong(1), rs.getString(2)),
      key
    );
    if (rows.isEmpty()) throw fail(ROLE_NOT_FOUND, "Role not found");
    return rows.getFirst();
  }

  private void ensureVersion(long v) {
    if (v == Long.MAX_VALUE) throw fail(
      AUTHORIZATION_VERSION_EXHAUSTED,
      "Authorization version is exhausted"
    );
  }

  private static String normalized(String value) {
    return value == null ? "" : value.trim();
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  static String departmentCode(String value) {
    String code = normalized(value).toUpperCase(java.util.Locale.ROOT);
    if (!code.matches("[A-Z][A-Z0-9_]{1,31}")) {
      throw fail(
        INVALID_QUERY,
        "Department code must contain 2-32 uppercase letters, digits, or underscores"
      );
    }
    return code;
  }

  static String departmentName(String value) {
    String name = normalized(value);
    if (name.isEmpty() || name.length() > 100) throw fail(
      INVALID_QUERY,
      "Department name is invalid"
    );
    return name;
  }

  private static AdminManagementException fail(
    AdminManagementException.Reason reason,
    String message
  ) {
    return new AdminManagementException(reason, message);
  }

  private static String hash(String value) {
    try {
      return java.util.HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(
          value.getBytes(StandardCharsets.UTF_8)
        )
      );
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Map<String, Object> map(Object... values) {
    Map<String, Object> result = new LinkedHashMap<>();
    for (int i = 0; i < values.length; i += 2) result.put(
      (String) values[i],
      values[i + 1]
    );
    return result;
  }

  private String storedReviewReason(String roleKey, String reviewReason) {
    try {
      return RegistrationRolePolicy.reviewedReason(roleKey, reviewReason);
    } catch (IllegalArgumentException e) {
      throw fail(INVALID_QUERY, e.getMessage());
    }
  }

  private record ReviewHint(
    long userId,
    long departmentId,
    String requestedRoleKey
  ) {}

  private record LockedReview(
    String status,
    String userStatus,
    String departmentStatus,
    long authorizationVersion
  ) {}

  private record LockedUser(String status, Long departmentId, long version) {}

  private record LockedDepartment(
    String code,
    String name,
    Long parentId,
    String status
  ) {}

  private record Role(long id, String status) {}
}
