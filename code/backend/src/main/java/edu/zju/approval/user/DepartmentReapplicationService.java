package edu.zju.approval.user;

import static edu.zju.approval.admin.AdminManagementException.Reason.MEMBERSHIP_REQUEST_PENDING;
import static edu.zju.approval.admin.AdminManagementException.Reason.REAPPLICATION_NOT_ALLOWED;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.admin.AdminManagementException;
import java.util.LinkedHashMap;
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
public class DepartmentReapplicationService {

  private final JdbcTemplate jdbc;
  private final ObjectMapper json;

  public DepartmentReapplicationService(JdbcTemplate jdbc, ObjectMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  @Transactional
  public MembershipRequestRecord reapply(long userId, long departmentId) {
    var user = jdbc.query(
      "SELECT status FROM users WHERE id=? FOR UPDATE",
      (rs, n) -> rs.getString(1),
      userId
    );
    if (
      user.isEmpty() || !"PENDING_CONFIRMATION".equals(user.getFirst())
    ) throw new AdminManagementException(
      REAPPLICATION_NOT_ALLOWED,
      "Only pending users may reapply"
    );
    var department = jdbc.query(
      "SELECT department_code,name,status FROM departments WHERE id=? FOR UPDATE",
      (rs, n) ->
        new String[] { rs.getString(1), rs.getString(2), rs.getString(3) },
      departmentId
    );
    if (
      department.isEmpty() || !"ACTIVE".equals(department.getFirst()[2])
    ) throw new UserIdentityException(
      UserIdentityException.Reason.REQUESTED_DEPARTMENT_UNAVAILABLE,
      "Requested department is unavailable"
    );
    var latest = jdbc.query(
      "SELECT id,status,requested_department_id,created_at FROM membership_requests WHERE user_id=? AND request_type='DEPARTMENT_JOIN' ORDER BY id DESC LIMIT 1 FOR UPDATE",
      (rs, n) ->
        Map.of(
          "id",
          rs.getLong(1),
          "status",
          rs.getString(2),
          "departmentId",
          rs.getLong(3),
          "createdAt",
          rs.getTimestamp(4).toLocalDateTime()
        ),
      userId
    );
    if (
      latest.isEmpty() || !"REJECTED".equals(latest.getFirst().get("status"))
    ) {
      if (
        !latest.isEmpty() && "PENDING".equals(latest.getFirst().get("status"))
      ) throw new AdminManagementException(
        MEMBERSHIP_REQUEST_PENDING,
        "A membership request is already pending",
        Map.of("recentRequest", latest.getFirst())
      );
      throw new AdminManagementException(
        REAPPLICATION_NOT_ALLOWED,
        "The latest request must be rejected before reapplication"
      );
    }
    jdbc.update(
      "INSERT INTO membership_requests(user_id,request_type,requested_department_id,requested_role_id,status) VALUES(?,'DEPARTMENT_JOIN',?,NULL,'PENDING')",
      userId,
      departmentId
    );
    long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    String operationId = UUID.randomUUID().toString();
    try {
      Map<String, Object> before = new LinkedHashMap<>();
      before.put("membershipId", latest.getFirst().get("id"));
      before.put("status", "REJECTED");
      Map<String, Object> after = new LinkedHashMap<>();
      after.put("membershipId", id);
      after.put("status", "PENDING");
      after.put("departmentId", departmentId);
      jdbc.update(
        "INSERT INTO admin_audit_logs(" +
          "actor_id,actor_kind,actor_label,operation_id,action,target_type," +
          "target_id,before_summary,after_summary,reason," +
          "idempotency_record_id,request_key) " +
          "VALUES(?,'USER',NULL,?,'DEPARTMENT_REAPPLIED'," +
          "'MEMBERSHIP_REQUEST',?,?,?,?,NULL,NULL)",
        userId,
        operationId,
        id,
        json.writeValueAsString(before),
        json.writeValueAsString(after),
        null
      );
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException("Audit serialization failed", e);
    }
    return new MembershipRequestRecord(
      id,
      userId,
      "DEPARTMENT_JOIN",
      "PENDING",
      departmentId,
      department.getFirst()[0],
      department.getFirst()[1],
      java.time.LocalDateTime.now()
    );
  }
}
