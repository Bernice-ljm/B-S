package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.*;

import edu.zju.approval.auth.RegistrationRolePolicy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(
  name = "app.persistence.enabled",
  havingValue = "true",
  matchIfMissing = true
)
public class AdminCommandSupport {

  static final String DEPARTMENT_SELECT =
    AdminRecordRepository.DEPARTMENT_SELECT;
  final JdbcTemplate jdbc;
  private final AdminCommandJournal commandJournal;
  final AdminRecordRepository records;
  final IdentityReviewPolicy reviewPolicy;

  public AdminCommandSupport(
    JdbcTemplate jdbc,
    AdminCommandJournal commandJournal,
    AdminRecordRepository records,
    IdentityReviewPolicy reviewPolicy
  ) {
    this.jdbc = jdbc;
    this.commandJournal = commandJournal;
    this.records = records;
    this.reviewPolicy = reviewPolicy;
  }

  ReviewHint reviewHint(long id) {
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

  LockedReview lockReview(long id) {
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

  void lockRoles(List<String> keys) {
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

  void lockUsers(long... ids) {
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

  void verifyAdmin(long actorId) {
    Integer count = jdbc.queryForObject(
      "SELECT COUNT(*) FROM users u " +
        "JOIN user_roles ur ON ur.user_id=u.id " +
        "JOIN roles r ON r.id=ur.role_id " +
        "WHERE u.id=? AND u.status='ACTIVE' " +
        "AND r.role_key IN ('ROOT_ADMIN','SYSTEM_ADMIN') AND r.status='ACTIVE'",
      Integer.class,
      actorId
    );
    if (count == null || count != 1) throw fail(
      USER_STATE_CONFLICT,
      "Administrator authority changed"
    );
  }

  boolean isRootAdmin(long actorId) {
    return hasRole(actorId, "ROOT_ADMIN");
  }

  AdminCommandJournal.Entry claim(
    long actor,
    String operation,
    String key,
    long resource,
    String requestHash
  ) {
    return commandJournal.claim(actor, operation, key, resource, requestHash);
  }

  <T> T replay(AdminCommandJournal.Entry entry, Class<T> type) {
    return commandJournal.replay(entry, type);
  }

  void complete(long id, Object result) {
    commandJournal.complete(id, result);
  }

  void audit(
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

  void lockDepartment(long id) {
    jdbc.queryForObject(
      "SELECT id FROM departments WHERE id=? FOR UPDATE",
      Long.class,
      id
    );
  }

  void lockDepartments(List<Long> ids) {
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

  Long departmentParentHint(long id) {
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

  LockedDepartment lockedDepartment(long id) {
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

  boolean departmentCodeExists(String code, Long excludedId) {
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

  boolean wouldCreateDepartmentCycle(long departmentId, long parentId) {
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

  void verifyDepartmentCanBeDisabled(long id) {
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

  boolean activeDepartment(long id) {
    return Boolean.TRUE.equals(
      jdbc.queryForObject(
        "SELECT status='ACTIVE' FROM departments WHERE id=? FOR UPDATE",
        Boolean.class,
        id
      )
    );
  }

  void lockUserRoles(long id) {
    jdbc.queryForList(
      "SELECT role_id FROM user_roles WHERE user_id=? ORDER BY user_id,role_id FOR UPDATE",
      Long.class,
      id
    );
  }

  boolean hasRole(long id, String role) {
    return Boolean.TRUE.equals(
      jdbc.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key=?)",
        Boolean.class,
        id,
        role
      )
    );
  }

  void requireNonRootTarget(long userId) {
    if (hasRole(userId, "ROOT_ADMIN")) throw fail(
      ROOT_ADMIN_PROTECTED,
      "The highest approval account is protected from ordinary administration"
    );
  }

  long activeAdminCount() {
    return jdbc.queryForObject(
      "SELECT COUNT(*) FROM users u " +
        "JOIN user_roles ur ON ur.user_id=u.id " +
        "JOIN roles r ON r.id=ur.role_id " +
        "WHERE u.status='ACTIVE' AND r.role_key='SYSTEM_ADMIN' " +
        "AND r.status='ACTIVE'",
      Long.class
    );
  }

  LockedUser lockedUser(long id) {
    return jdbc.queryForObject(
      "SELECT status,department_id,authorization_version FROM users WHERE id=?",
      (rs, n) ->
        new LockedUser(rs.getString(1), (Long) rs.getObject(2), rs.getLong(3)),
      id
    );
  }

  Role roleId(String key) {
    var rows = jdbc.query(
      "SELECT id,status FROM roles WHERE role_key=?",
      (rs, n) -> new Role(rs.getLong(1), rs.getString(2)),
      key
    );
    if (rows.isEmpty()) throw fail(ROLE_NOT_FOUND, "Role not found");
    return rows.getFirst();
  }

  void ensureVersion(long v) {
    if (v == Long.MAX_VALUE) throw fail(
      AUTHORIZATION_VERSION_EXHAUSTED,
      "Authorization version is exhausted"
    );
  }

  static String normalized(String value) {
    return value == null ? "" : value.trim();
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

  static AdminManagementException fail(
    AdminManagementException.Reason reason,
    String message
  ) {
    return new AdminManagementException(reason, message);
  }

  static String hash(String value) {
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

  static Map<String, Object> map(Object... values) {
    Map<String, Object> result = new LinkedHashMap<>();
    for (int i = 0; i < values.length; i += 2) result.put(
      (String) values[i],
      values[i + 1]
    );
    return result;
  }

  String storedReviewReason(String roleKey, String reviewReason) {
    try {
      return RegistrationRolePolicy.reviewedReason(roleKey, reviewReason);
    } catch (IllegalArgumentException e) {
      throw fail(INVALID_QUERY, e.getMessage());
    }
  }

  record ReviewHint(
    long userId,
    long departmentId,
    String requestedRoleKey
  ) {}

  record LockedReview(
    String status,
    String userStatus,
    String departmentStatus,
    long authorizationVersion
  ) {}

  record LockedUser(String status, Long departmentId, long version) {}

  record LockedDepartment(
    String code,
    String name,
    Long parentId,
    String status
  ) {}

  record Role(long id, String status) {}
}


