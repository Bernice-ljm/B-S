package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.IDEMPOTENCY_CONFLICT;
import static edu.zju.approval.admin.AdminManagementException.Reason.IDEMPOTENCY_IN_PROGRESS;
import static edu.zju.approval.admin.AdminManagementException.Reason.PERSISTENCE_CONFLICT;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
  name = "app.persistence.enabled",
  havingValue = "true",
  matchIfMissing = true
)
final class AdminCommandJournal {

  private final JdbcTemplate jdbc;
  private final ObjectMapper json;

  AdminCommandJournal(JdbcTemplate jdbc, ObjectMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  Entry claim(
    long actorId,
    String operation,
    String key,
    long resourceId,
    String requestHash
  ) {
    var existing = jdbc.query(
      "SELECT id,request_hash,status,saved_result FROM idempotency_records " +
        "WHERE actor_id=? AND operation=? AND idempotency_key=? FOR UPDATE",
      (rs, row) ->
        new Entry(
          rs.getLong(1),
          rs.getString(2),
          rs.getString(3),
          rs.getString(4),
          true
        ),
      actorId,
      operation,
      key
    );
    if (!existing.isEmpty()) {
      Entry entry = existing.getFirst();
      if (!entry.requestHash().equals(requestHash)) {
        throw failure(
          IDEMPOTENCY_CONFLICT,
          "Idempotency key is bound to another request"
        );
      }
      if (!"SUCCEEDED".equals(entry.status())) {
        throw failure(
          IDEMPOTENCY_IN_PROGRESS,
          "Command is already in progress"
        );
      }
      if (entry.savedResult() == null || entry.savedResult().isBlank()) {
        throw failure(
          PERSISTENCE_CONFLICT,
          "Saved idempotency result is unavailable"
        );
      }
      return entry;
    }

    jdbc.update(
      "INSERT INTO idempotency_records(actor_id,operation,idempotency_key,resource_id," +
        "draft_version,request_hash,status) VALUES(?,?,?,?,NULL,?,'PROCESSING')",
      actorId,
      operation,
      key,
      resourceId,
      requestHash
    );
    long id = jdbc.queryForObject(
      "SELECT id FROM idempotency_records WHERE actor_id=? AND operation=? AND idempotency_key=?",
      Long.class,
      actorId,
      operation,
      key
    );
    return new Entry(id, requestHash, "PROCESSING", null, false);
  }

  <T> T replay(Entry entry, Class<T> type) {
    try {
      return json.readValue(entry.savedResult(), type);
    } catch (JsonProcessingException exception) {
      throw failure(
        PERSISTENCE_CONFLICT,
        "Saved idempotency result is invalid"
      );
    }
  }

  void complete(long id, Object result) {
    try {
      int updated = jdbc.update(
        "UPDATE idempotency_records SET status='SUCCEEDED',saved_result=?," +
          "completed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PROCESSING'",
        json.writeValueAsString(result),
        id
      );
      if (updated != 1) {
        throw failure(
          PERSISTENCE_CONFLICT,
          "Idempotency completion conflicted"
        );
      }
    } catch (JsonProcessingException exception) {
      throw failure(PERSISTENCE_CONFLICT, "Unable to save command result");
    }
  }

  void audit(
    long actorId,
    String operationId,
    String action,
    String targetType,
    long targetId,
    Map<String, Object> before,
    Map<String, Object> after,
    String reason,
    long idempotencyId,
    String requestKey
  ) {
    try {
      jdbc.update(
        "INSERT INTO admin_audit_logs(actor_id,actor_kind,actor_label,operation_id,action," +
          "target_type,target_id,before_summary,after_summary,reason,idempotency_record_id," +
          "request_key) VALUES(?,'USER',NULL,?,?,?,?,?,?,?,?,?)",
        actorId,
        operationId,
        action,
        targetType,
        targetId,
        json.writeValueAsString(before),
        json.writeValueAsString(after),
        blankToNull(reason),
        idempotencyId,
        requestKey
      );
    } catch (JsonProcessingException exception) {
      throw failure(PERSISTENCE_CONFLICT, "Unable to save audit event");
    }
  }

  record Entry(
    long id,
    String requestHash,
    String status,
    String savedResult,
    boolean replay
  ) {}

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static AdminManagementException failure(
    AdminManagementException.Reason reason,
    String message
  ) {
    return new AdminManagementException(reason, message);
  }
}
