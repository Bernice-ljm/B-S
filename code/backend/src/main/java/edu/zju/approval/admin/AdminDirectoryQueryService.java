package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.INVALID_QUERY;
import static edu.zju.approval.admin.AdminManagementException.Reason.ROOT_ADMIN_PROTECTED;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(
  name = "app.persistence.enabled",
  havingValue = "true",
  matchIfMissing = true
)
public final class AdminDirectoryQueryService {

  private static final List<String> ACCOUNT_STATUSES = List.of(
    "PENDING_CONFIRMATION",
    "ACTIVE",
    "DISABLED"
  );

  private final JdbcTemplate jdbc;
  private final AdminRecordRepository records;

  public AdminDirectoryQueryService(
    JdbcTemplate jdbc,
    AdminRecordRepository records
  ) {
    this.jdbc = jdbc;
    this.records = records;
  }

  AdminModels.PageView<AdminModels.UserView> listUsers(
    String status,
    Long departmentId,
    String roleKey,
    String keyword,
    int page,
    int size
  ) {
    validatePage(page, size);
    if (status != null && !ACCOUNT_STATUSES.contains(status)) throw failure(
      "Invalid account status"
    );
    String where =
      " WHERE NOT EXISTS(SELECT 1 FROM user_roles root_ur " +
      "JOIN roles root_r ON root_r.id=root_ur.role_id " +
      "WHERE root_ur.user_id=u.id AND root_r.role_key='ROOT_ADMIN')";
    List<Object> args = new ArrayList<>();
    if (status != null) {
      where += " AND u.status=?";
      args.add(status);
    }
    if (departmentId != null) {
      where += " AND u.department_id=?";
      args.add(departmentId);
    }
    if (roleKey != null && !roleKey.isBlank()) {
      where +=
        " AND EXISTS(SELECT 1 FROM user_roles x " +
        "JOIN roles xr ON xr.id=x.role_id " +
        "WHERE x.user_id=u.id AND xr.role_key=?)";
      args.add(roleKey);
    }
    if (keyword != null && !keyword.isBlank()) {
      where +=
        " AND (u.username LIKE ? OR u.full_name LIKE ? OR u.email LIKE ?)";
      String value = "%" + keyword.trim() + "%";
      args.add(value);
      args.add(value);
      args.add(value);
    }
    long total = jdbc.queryForObject(
      "SELECT COUNT(*) FROM users u" + where,
      Long.class,
      args.toArray()
    );
    args.add(size);
    args.add((long) page * size);
    var items = jdbc.query(
      records.userSelect() +
        where +
        " GROUP BY u.id,d.id ORDER BY u.id LIMIT ? OFFSET ?",
      records::mapUser,
      args.toArray()
    );
    return new AdminModels.PageView<>(items, page, size, total);
  }

  AdminModels.UserView user(long userId) {
    requireNonRootTarget(userId);
    return records.findUser(userId);
  }

  List<AdminModels.RoleView> roles(long actorId) {
    String excludedRoles = isRootAdmin(actorId)
      ? "('ROOT_ADMIN')"
      : "('ROOT_ADMIN','SYSTEM_ADMIN')";
    return jdbc.query(
      "SELECT role_key,display_name,status FROM roles " +
        "WHERE role_key NOT IN " + excludedRoles + " ORDER BY role_key",
      (rs, row) ->
        new AdminModels.RoleView(
          rs.getString(1),
          rs.getString(2),
          rs.getString(3)
        )
    );
  }

  List<AdminModels.DepartmentView> departmentOptions() {
    return jdbc.query(
      "SELECT id,department_code,name,status FROM departments " +
        "WHERE status='ACTIVE' ORDER BY name,id",
      (rs, row) ->
        new AdminModels.DepartmentView(
          rs.getLong(1),
          rs.getString(2),
          rs.getString(3),
          rs.getString(4)
        )
    );
  }

  private boolean isRootAdmin(long actorId) {
    Integer count = jdbc.queryForObject(
      "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id=ur.role_id " +
        "WHERE ur.user_id=? AND r.role_key='ROOT_ADMIN' AND r.status='ACTIVE'",
      Integer.class,
      actorId
    );
    return count != null && count > 0;
  }

  AdminModels.PageView<AdminModels.ManagedDepartmentView> listDepartments(
    String status,
    String keyword,
    int page,
    int size
  ) {
    validatePage(page, size);
    if (status != null && !List.of("ACTIVE", "DISABLED").contains(status)) {
      throw failure("Invalid department status");
    }
    String where = " WHERE 1=1";
    List<Object> args = new ArrayList<>();
    if (status != null) {
      where += " AND d.status=?";
      args.add(status);
    }
    String normalizedKeyword = blankToNull(keyword);
    if (normalizedKeyword != null && normalizedKeyword.length() > 100) {
      throw failure("Department keyword is too long");
    }
    if (normalizedKeyword != null) {
      where += " AND (d.department_code LIKE ? OR d.name LIKE ?)";
      String value = "%" + normalizedKeyword + "%";
      args.add(value);
      args.add(value);
    }
    long total = jdbc.queryForObject(
      "SELECT COUNT(*) FROM departments d" + where,
      Long.class,
      args.toArray()
    );
    args.add(size);
    args.add((long) page * size);
    var items = jdbc.query(
      records.departmentSelect() +
        where +
        " ORDER BY d.name,d.id LIMIT ? OFFSET ?",
      records::mapDepartment,
      args.toArray()
    );
    return new AdminModels.PageView<>(items, page, size, total);
  }

  private void requireNonRootTarget(long userId) {
    Integer root = jdbc.queryForObject(
      "SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id=ur.role_id " +
        "WHERE ur.user_id=? AND r.role_key='ROOT_ADMIN'",
      Integer.class,
      userId
    );
    if (root != null && root > 0) throw new AdminManagementException(
      ROOT_ADMIN_PROTECTED,
      "The highest approval account is protected from ordinary administration"
    );
  }

  private static void validatePage(int page, int size) {
    if (page < 0 || size < 1 || size > 100) throw failure("Invalid pagination");
  }

  private static String blankToNull(String value) {
    if (value == null || value.isBlank()) return null;
    return value.trim();
  }

  private static AdminManagementException failure(String message) {
    return new AdminManagementException(INVALID_QUERY, message);
  }
}
