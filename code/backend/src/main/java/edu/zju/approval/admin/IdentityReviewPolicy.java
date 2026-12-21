package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.IDENTITY_REVIEW_ACCESS_DENIED;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
  name = "app.persistence.enabled",
  havingValue = "true",
  matchIfMissing = true
)
final class IdentityReviewPolicy {

  private final JdbcTemplate jdbc;

  IdentityReviewPolicy(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  Scope scopeFor(long actorId) {
    var rows = jdbc.query(
      "SELECT u.department_id,u.status," +
        "GROUP_CONCAT(r.role_key ORDER BY r.role_key) FROM users u " +
        "JOIN user_roles ur ON ur.user_id=u.id JOIN roles r ON r.id=ur.role_id " +
        "WHERE u.id=? AND r.status='ACTIVE' GROUP BY u.id,u.department_id,u.status",
      (rs, row) ->
        new Reviewer(
          (Long) rs.getObject(1),
          rs.getString(2),
          List.of(rs.getString(3).split(","))
        ),
      actorId
    );
    if (rows.isEmpty() || !"ACTIVE".equals(rows.getFirst().status())) {
      throw denied("Identity review access is unavailable");
    }

    Reviewer reviewer = rows.getFirst();
    if (reviewer.roles().contains("ROOT_ADMIN")) {
      return new Scope(
        Kind.ROOT,
        "ROOT_ADMIN",
        " AND mr.reason LIKE '@registration-role=SYSTEM_ADMIN%'",
        List.of(),
        null
      );
    }
    if (reviewer.roles().contains("SYSTEM_ADMIN")) {
      return new Scope(
        Kind.GLOBAL,
        "SYSTEM_ADMIN",
        " AND (mr.reason IS NULL OR mr.reason NOT LIKE '@registration-role=SYSTEM_ADMIN%')",
        List.of(),
        null
      );
    }
    if (
      reviewer.roles().contains("DEPARTMENT_ADMIN") &&
      reviewer.departmentId() != null
    ) {
      return new Scope(
        Kind.DEPARTMENT,
        "DEPARTMENT_ADMIN",
        " AND mr.requested_department_id=?" +
          " AND (mr.reason IS NULL OR (mr.reason NOT LIKE '@registration-role=SYSTEM_ADMIN%'" +
          " AND mr.reason NOT LIKE '@registration-role=DEPARTMENT_ADMIN%'))",
        List.of(reviewer.departmentId()),
        reviewer.departmentId()
      );
    }
    throw denied("Identity review access is unavailable");
  }

  void requireAccess(Scope scope, long departmentId, String requestedRoleKey) {
    boolean allowed = switch (scope.kind()) {
      case ROOT -> "SYSTEM_ADMIN".equals(requestedRoleKey);
      case GLOBAL -> !"SYSTEM_ADMIN".equals(requestedRoleKey);
      case DEPARTMENT -> scope.departmentId() != null &&
      scope.departmentId() == departmentId &&
      !List.of("SYSTEM_ADMIN", "DEPARTMENT_ADMIN").contains(requestedRoleKey);
    };
    if (!allowed) {
      throw denied(
        "This identity request is outside the administrator's review scope"
      );
    }
  }

  void verifyAuthority(long actorId, String authorityRole) {
    Integer count = jdbc.queryForObject(
      "SELECT COUNT(*) FROM users u " +
        "JOIN user_roles ur ON ur.user_id=u.id JOIN roles r ON r.id=ur.role_id " +
        "WHERE u.id=? AND u.status='ACTIVE' AND r.role_key=? AND r.status='ACTIVE'",
      Integer.class,
      actorId,
      authorityRole
    );
    if (count == null || count != 1) {
      throw denied("Administrator review authority changed");
    }
  }

  enum Kind {
    ROOT,
    GLOBAL,
    DEPARTMENT,
  }

  record Scope(
    Kind kind,
    String authorityRole,
    String sql,
    List<Object> args,
    Long departmentId
  ) {}

  private record Reviewer(
    Long departmentId,
    String status,
    List<String> roles
  ) {}

  private static AdminManagementException denied(String message) {
    return new AdminManagementException(IDENTITY_REVIEW_ACCESS_DENIED, message);
  }
}
