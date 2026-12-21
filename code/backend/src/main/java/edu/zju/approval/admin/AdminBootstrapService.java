package edu.zju.approval.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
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
public class AdminBootstrapService {

  private final JdbcTemplate jdbc;
  private final ObjectMapper json;

  public AdminBootstrapService(JdbcTemplate jdbc, ObjectMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  @Transactional
  public void bootstrap(String username, String reason, String actorLabel) {
    var targetHint = jdbc.query(
      "SELECT u.id,mr.requested_department_id FROM users u " +
        "JOIN membership_requests mr ON mr.user_id=u.id " +
        "AND mr.request_type='DEPARTMENT_JOIN' AND mr.status='PENDING' " +
        "WHERE u.username=?",
      (rs, n) -> new long[] { rs.getLong(1), rs.getLong(2) },
      username
    );
    if (targetHint.size() != 1) throw new IllegalStateException(
      "Bootstrap target must have one pending department request"
    );
    long targetId = targetHint.getFirst()[0],
      departmentId = targetHint.getFirst()[1];
    Long syntheticId = jdbc.query(
      "SELECT id FROM users WHERE id=1 AND username='admin.demo' AND email='admin.demo@example.test'",
      rs -> {
        return rs.next() ? rs.getLong(1) : null;
      }
    );
    String operationId = UUID.randomUUID().toString();
    jdbc.update(
      "INSERT INTO bootstrap_completion_records(marker_key,operation_id,actor_label,target_user_id,reason,completed_at) VALUES('INITIAL_SYSTEM_ADMIN',?,?,?,?,NULL)",
      operationId,
      actorLabel,
      targetId,
      reason
    );
    jdbc.queryForList(
      "SELECT role_key FROM roles WHERE role_key IN ('EMPLOYEE','SYSTEM_ADMIN') ORDER BY role_key FOR UPDATE",
      String.class
    );
    var ids = syntheticId == null || syntheticId == targetId
      ? List.of(targetId)
      : java.util.stream.Stream.of(targetId, syntheticId).sorted().toList();
    String marks = String.join(
      ",",
      java.util.Collections.nCopies(ids.size(), "?")
    );
    jdbc.queryForList(
      "SELECT id FROM users WHERE id IN (" + marks + ") ORDER BY id FOR UPDATE",
      Long.class,
      ids.toArray()
    );
    long activeAdmins = jdbc.queryForObject(
      "SELECT COUNT(*) FROM users u " +
        "JOIN user_roles ur ON ur.user_id=u.id " +
        "JOIN roles r ON r.id=ur.role_id " +
        "WHERE u.status='ACTIVE' AND r.role_key='SYSTEM_ADMIN' " +
        "AND r.status='ACTIVE'",
      Long.class
    );
    if (
      activeAdmins > 1 || (activeAdmins == 1 && syntheticId == null)
    ) throw new IllegalStateException(
      "A non-synthetic active administrator already exists"
    );
    jdbc.queryForObject(
      "SELECT id FROM departments WHERE id=? AND status='ACTIVE' FOR UPDATE",
      Long.class,
      departmentId
    );
    long requestId = jdbc.queryForObject(
      "SELECT id FROM membership_requests WHERE user_id=? AND request_type='DEPARTMENT_JOIN' AND status='PENDING' FOR UPDATE",
      Long.class,
      targetId
    );
    jdbc.queryForList(
      "SELECT role_id FROM user_roles WHERE user_id IN (" +
        marks +
        ") ORDER BY user_id,role_id FOR UPDATE",
      Long.class,
      ids.toArray()
    );
    Long version = jdbc.queryForObject(
      "SELECT authorization_version FROM users WHERE id=? AND status='PENDING_CONFIRMATION'",
      Long.class,
      targetId
    );
    if (
      version == null || version == Long.MAX_VALUE
    ) throw new IllegalStateException(
      "Bootstrap target state or version is invalid"
    );
    jdbc.update(
      "UPDATE membership_requests SET status='APPROVED',reason=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PENDING'",
      reason,
      syntheticId == null ? targetId : syntheticId,
      requestId
    );
    jdbc.update(
      "UPDATE users SET status='ACTIVE',department_id=?,authorization_version=authorization_version+1 WHERE id=?",
      departmentId,
      targetId
    );
    jdbc.update(
      "INSERT INTO user_roles(user_id,role_id,granted_by) SELECT ?,id,COALESCE(?,?) FROM roles WHERE role_key IN ('EMPLOYEE','SYSTEM_ADMIN')",
      targetId,
      syntheticId,
      targetId
    );
    audit(
      actorLabel,
      operationId,
      "BOOTSTRAP_ADMIN",
      targetId,
      Map.of("status", "PENDING_CONFIRMATION"),
      map(
        "status",
        "ACTIVE",
        "departmentId",
        departmentId,
        "membershipId",
        requestId,
        "roleKeys",
        List.of("EMPLOYEE", "SYSTEM_ADMIN"),
        "authorizationVersion",
        version + 1
      ),
      reason
    );
    if (syntheticId != null && syntheticId != targetId && activeAdmins == 1) {
      Long sv = jdbc.queryForObject(
        "SELECT authorization_version FROM users WHERE id=?",
        Long.class,
        syntheticId
      );
      if (sv == Long.MAX_VALUE) throw new IllegalStateException(
        "Synthetic administrator authorization version is exhausted"
      );
      jdbc.update(
        "DELETE ur FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key='SYSTEM_ADMIN'",
        syntheticId
      );
      jdbc.update(
        "UPDATE users SET status='DISABLED',authorization_version=authorization_version+1 WHERE id=?",
        syntheticId
      );
      audit(
        actorLabel,
        operationId,
        "SYNTHETIC_ADMIN_RETIRED",
        syntheticId,
        map(
          "status",
          "ACTIVE",
          "roleKey",
          "SYSTEM_ADMIN",
          "authorizationVersion",
          sv
        ),
        map(
          "status",
          "DISABLED",
          "roleKey",
          null,
          "authorizationVersion",
          sv + 1
        ),
        reason
      );
    }
    if (
      jdbc.update(
        "UPDATE bootstrap_completion_records SET completed_at=CURRENT_TIMESTAMP(3) WHERE marker_key='INITIAL_SYSTEM_ADMIN' AND completed_at IS NULL"
      ) !=
      1
    ) throw new IllegalStateException("Bootstrap completion marker conflicted");
  }

  private void audit(
    String actor,
    String op,
    String action,
    long target,
    Map<String, Object> before,
    Map<String, Object> after,
    String reason
  ) {
    try {
      jdbc.update(
        "INSERT INTO admin_audit_logs(" +
          "actor_id,actor_kind,actor_label,operation_id,action,target_type," +
          "target_id,before_summary,after_summary,reason," +
          "idempotency_record_id,request_key) " +
          "VALUES(NULL,'BOOTSTRAP',?,?,?,'USER',?,?,?,?,NULL,NULL)",
        actor,
        op,
        action,
        target,
        json.writeValueAsString(before),
        json.writeValueAsString(after),
        reason
      );
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(
        "Bootstrap audit serialization failed",
        e
      );
    }
  }

  private static Map<String, Object> map(Object... v) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i < v.length; i += 2) m.put((String) v[i], v[i + 1]);
    return m;
  }
}
