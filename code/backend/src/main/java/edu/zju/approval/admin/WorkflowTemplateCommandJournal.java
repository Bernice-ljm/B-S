package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.IDEMPOTENCY_CONFLICT;
import static edu.zju.approval.admin.AdminManagementException.Reason.IDEMPOTENCY_IN_PROGRESS;
import static edu.zju.approval.admin.AdminManagementException.Reason.PERSISTENCE_CONFLICT;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(
    name = "app.persistence.enabled",
    havingValue = "true",
    matchIfMissing = true
)
final class WorkflowTemplateCommandJournal {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    WorkflowTemplateCommandJournal(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    Entry claim(
        long actor,
        String operation,
        String key,
        long resource,
        String requestHash
    ) {
        var rows = jdbc.query(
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
            actor,
            operation,
            key
        );
        if (!rows.isEmpty()) {
            Entry existing = rows.getFirst();
            if (!existing.hash().equals(requestHash)) {
                throw failure(
                    IDEMPOTENCY_CONFLICT,
                    "Idempotency key is bound to another template command"
                );
            }
            if (!"SUCCEEDED".equals(existing.status()) || existing.result() == null) {
                throw failure(
                    IDEMPOTENCY_IN_PROGRESS,
                    "Template command is already in progress"
                );
            }
            return existing;
        }

        jdbc.update(
            "INSERT INTO idempotency_records(actor_id,operation,idempotency_key,resource_id," +
                "draft_version,request_hash,status) VALUES(?,?,?,?,NULL,?,'PROCESSING')",
            actor,
            operation,
            key,
            resource,
            requestHash
        );
        long id = jdbc.queryForObject(
            "SELECT id FROM idempotency_records WHERE actor_id=? AND operation=? AND idempotency_key=?",
            Long.class,
            actor,
            operation,
            key
        );
        return new Entry(id, requestHash, "PROCESSING", null, false);
    }

    <T> T replay(Entry entry, Class<T> type) {
        try {
            return json.readValue(entry.result(), type);
        } catch (Exception exception) {
            throw failure(
                PERSISTENCE_CONFLICT,
                "Saved template command result is invalid"
            );
        }
    }

    void complete(long id, Object result) {
        try {
            jdbc.update(
                "UPDATE idempotency_records SET status='SUCCEEDED',saved_result=?," +
                    "completed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PROCESSING'",
                json.writeValueAsString(result),
                id
            );
        } catch (Exception exception) {
            throw failure(
                PERSISTENCE_CONFLICT,
                "Unable to save template command result"
            );
        }
    }

    void audit(
        long actor,
        String action,
        long target,
        Map<String, Object> before,
        Map<String, Object> after,
        String key,
        long idempotencyId
    ) {
        try {
            jdbc.update(
                "INSERT INTO admin_audit_logs(actor_id,actor_kind,actor_label,operation_id,action," +
                    "target_type,target_id,before_summary,after_summary,reason,idempotency_record_id," +
                    "request_key) VALUES(?,'USER',NULL,?,?,'WORKFLOW_TEMPLATE',?,?,?,NULL,?,?)",
                actor,
                UUID.randomUUID().toString(),
                action,
                target,
                json.writeValueAsString(before),
                json.writeValueAsString(after),
                idempotencyId,
                key
            );
        } catch (Exception exception) {
            throw failure(
                PERSISTENCE_CONFLICT,
                "Unable to persist workflow template audit event"
            );
        }
    }

    record Entry(
        long id,
        String hash,
        String status,
        String result,
        boolean replay
    ) {}

    private static AdminManagementException failure(
        AdminManagementException.Reason reason,
        String message
    ) {
        return new AdminManagementException(reason, message);
    }
}
