package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.DEPARTMENT_NOT_FOUND;
import static edu.zju.approval.admin.AdminManagementException.Reason.IDENTITY_REVIEW_NOT_FOUND;
import static edu.zju.approval.admin.AdminManagementException.Reason.USER_NOT_FOUND;

import edu.zju.approval.auth.RegistrationRoleOption;
import edu.zju.approval.auth.RegistrationRolePolicy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(
  name = "app.persistence.enabled",
  havingValue = "true",
  matchIfMissing = true
)
public class AdminRecordRepository {

  static final String DEPARTMENT_SELECT =
    "SELECT d.id,d.department_code,d.name,d.parent_id,p.name,d.status,d.created_at,d.updated_at," +
    "(SELECT COUNT(*) FROM users u WHERE u.department_id=d.id)," +
    "(SELECT COUNT(*) FROM departments c WHERE c.parent_id=d.id AND c.status='ACTIVE') " +
    "FROM departments d LEFT JOIN departments p ON p.id=d.parent_id";

  private final JdbcTemplate jdbc;

  public AdminRecordRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  String departmentSelect() {
    return DEPARTMENT_SELECT;
  }

  AdminModels.ManagedDepartmentView findDepartment(long id) {
    var rows = jdbc.query(
      DEPARTMENT_SELECT + " WHERE d.id=?",
      this::mapDepartment,
      id
    );
    if (rows.isEmpty()) throw failure(
      DEPARTMENT_NOT_FOUND,
      "Department not found"
    );
    return rows.getFirst();
  }

  AdminModels.ManagedDepartmentView mapDepartment(ResultSet rs, int row)
    throws SQLException {
    return new AdminModels.ManagedDepartmentView(
      rs.getLong(1),
      rs.getString(2),
      rs.getString(3),
      (Long) rs.getObject(4),
      rs.getString(5),
      rs.getString(6),
      rs.getLong(9),
      rs.getLong(10),
      rs.getObject(7, LocalDateTime.class),
      rs.getObject(8, LocalDateTime.class)
    );
  }

  String userSelect() {
    return (
      "SELECT u.id,u.username,u.full_name,u.email,u.status,u.created_at,u.updated_at," +
      "d.id,d.department_code,d.name,d.status,GROUP_CONCAT(r.role_key ORDER BY r.role_key) roles " +
      "FROM users u LEFT JOIN departments d ON d.id=u.department_id " +
      "LEFT JOIN user_roles ur ON ur.user_id=u.id LEFT JOIN roles r ON r.id=ur.role_id"
    );
  }

  AdminModels.UserView findUser(long id) {
    var rows = jdbc.query(
      userSelect() + " WHERE u.id=? GROUP BY u.id,d.id",
      this::mapUser,
      id
    );
    if (rows.isEmpty()) throw failure(USER_NOT_FOUND, "User not found");
    var user = rows.getFirst();
    return new AdminModels.UserView(
      user.userId(),
      user.username(),
      user.fullName(),
      user.email(),
      user.status(),
      user.formalDepartment(),
      user.roleKeys(),
      user.createdAt(),
      user.updatedAt(),
      recentIdentityRequest(id)
    );
  }

  AdminModels.UserView mapUser(ResultSet rs, int row) throws SQLException {
    Long departmentId = (Long) rs.getObject(8);
    var department = departmentId == null
      ? null
      : new AdminModels.DepartmentView(
          departmentId,
          rs.getString(9),
          rs.getString(10),
          rs.getString(11)
        );
    String roles = rs.getString(12);
    return new AdminModels.UserView(
      rs.getLong(1),
      rs.getString(2),
      rs.getString(3),
      rs.getString(4),
      rs.getString(5),
      department,
      roles == null ? List.of() : List.of(roles.split(",")),
      rs.getObject(6, LocalDateTime.class),
      rs.getObject(7, LocalDateTime.class),
      null
    );
  }

  String reviewSelect() {
    return (
      "SELECT mr.id,mr.request_type,mr.status,mr.reason,mr.created_at,mr.reviewed_by,mr.reviewed_at," +
      "u.id,u.username,u.full_name,u.email,u.status,u.created_at,u.updated_at," +
      "fd.id,fd.department_code,fd.name,fd.status,rd.id,rd.department_code,rd.name,rd.status," +
      "(SELECT GROUP_CONCAT(r.role_key ORDER BY r.role_key) FROM user_roles ur " +
      "JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=u.id) roles " +
      "FROM membership_requests mr JOIN users u ON u.id=mr.user_id " +
      "LEFT JOIN departments fd ON fd.id=u.department_id " +
      "JOIN departments rd ON rd.id=mr.requested_department_id"
    );
  }

  AdminModels.ReviewView findReview(long id, boolean locked) {
    String lock = locked ? " FOR UPDATE" : "";
    var rows = jdbc.query(
      reviewSelect() +
        " WHERE mr.id=? AND mr.request_type='DEPARTMENT_JOIN'" +
        lock,
      this::mapReview,
      id
    );
    if (rows.isEmpty()) throw failure(
      IDENTITY_REVIEW_NOT_FOUND,
      "Identity review not found"
    );
    return rows.getFirst();
  }

  AdminModels.ReviewView mapReview(ResultSet rs, int row) throws SQLException {
    Long formalId = (Long) rs.getObject(15);
    var formal = formalId == null
      ? null
      : new AdminModels.DepartmentView(
          formalId,
          rs.getString(16),
          rs.getString(17),
          rs.getString(18)
        );
    String roleText = rs.getString(23);
    var user = new AdminModels.UserView(
      rs.getLong(8),
      rs.getString(9),
      rs.getString(10),
      rs.getString(11),
      rs.getString(12),
      formal,
      roleText == null ? List.of() : List.of(roleText.split(",")),
      rs.getObject(13, LocalDateTime.class),
      rs.getObject(14, LocalDateTime.class),
      null
    );
    var requested = new AdminModels.DepartmentView(
      rs.getLong(19),
      rs.getString(20),
      rs.getString(21),
      rs.getString(22)
    );
    return new AdminModels.ReviewView(
      rs.getLong(1),
      user,
      rs.getString(2),
      rs.getString(3),
      requested,
      requestedRole(rs.getString(4)),
      RegistrationRolePolicy.reviewReason(rs.getString(4)),
      rs.getObject(5, LocalDateTime.class),
      (Long) rs.getObject(6),
      rs.getObject(7, LocalDateTime.class)
    );
  }

  private AdminModels.IdentityRequestSummary recentIdentityRequest(
    long userId
  ) {
    var rows = jdbc.query(
      "SELECT mr.id,mr.request_type,mr.status,mr.reason,mr.created_at,mr.reviewed_by," +
        "mr.reviewed_at,d.id,d.department_code,d.name,d.status FROM membership_requests mr " +
        "JOIN departments d ON d.id=mr.requested_department_id " +
        "WHERE mr.user_id=? AND mr.request_type='DEPARTMENT_JOIN' " +
        "ORDER BY mr.created_at DESC,mr.id DESC LIMIT 1",
      (rs, row) ->
        new AdminModels.IdentityRequestSummary(
          rs.getLong(1),
          rs.getString(2),
          rs.getString(3),
          new AdminModels.DepartmentView(
            rs.getLong(8),
            rs.getString(9),
            rs.getString(10),
            rs.getString(11)
          ),
          requestedRole(rs.getString(4)),
          RegistrationRolePolicy.reviewReason(rs.getString(4)),
          rs.getObject(5, LocalDateTime.class),
          (Long) rs.getObject(6),
          rs.getObject(7, LocalDateTime.class)
        ),
      userId
    );
    return rows.isEmpty() ? null : rows.getFirst();
  }

  private RegistrationRoleOption requestedRole(String storedReason) {
    return RegistrationRolePolicy.option(
      RegistrationRolePolicy.requestedRoleKey(storedReason)
    );
  }

  private static AdminManagementException failure(
    AdminManagementException.Reason reason,
    String message
  ) {
    return new AdminManagementException(reason, message);
  }
}
