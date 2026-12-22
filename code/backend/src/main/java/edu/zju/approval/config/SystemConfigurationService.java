package edu.zju.approval.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.admin.AdminManagementException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;

import static edu.zju.approval.admin.AdminManagementException.Reason.*;

/**
 * Auditable runtime configuration backed by the existing V1-V8 event and idempotency stores.
 */
@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class SystemConfigurationService {
    public static final long CONFIGURATION_TARGET_ID = 1L;
    public static final int DEFAULT_MAX_ATTACHMENTS = 20;
    public static final int DEFAULT_MAX_ATTACHMENTS_PER_EXPENSE = 5;
    public static final long DEFAULT_MAX_ATTACHMENT_TOTAL_BYTES = 50L * 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public SystemConfigurationService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public Settings current() {
        List<String> rows = jdbc.queryForList("""
                SELECT CAST(after_summary AS CHAR CHARACTER SET utf8mb4)
                  FROM admin_audit_logs
                 WHERE target_type='SYSTEM_CONFIGURATION'
                   AND target_id=? AND action='SYSTEM_CONFIGURATION_UPDATED'
                 ORDER BY id DESC LIMIT 1
                """, String.class, CONFIGURATION_TARGET_ID);
        if (rows.isEmpty()) return Settings.defaults();
        try {
            Settings settings = json.readValue(rows.getFirst(), Settings.class);
            validate(settings);
            return settings;
        } catch (JsonProcessingException | AdminManagementException ex) {
            throw new AdminManagementException(PERSISTENCE_CONFLICT,
                    "Stored system configuration is invalid");
        }
    }

    @Transactional
    public Settings update(long actorId, Settings requested, String reason, String idempotencyKey) {
        validate(requested);
        String normalizedReason = required(reason, 1000, "A change reason is required");
        String key = required(idempotencyKey, 80, "An idempotency key is required");
        lockAndVerifyAdministrator(actorId);
        String requestHash = sha256(write(requested) + "|" + normalizedReason);
        var existing = jdbc.query("""
                SELECT id,request_hash,status,CAST(saved_result AS CHAR CHARACTER SET utf8mb4)
                  FROM idempotency_records
                 WHERE actor_id=? AND operation='SYSTEM_CONFIG_UPDATE' AND idempotency_key=?
                 FOR UPDATE
                """, (rs, row) -> new Idempotency(rs.getLong(1), rs.getString(2),
                rs.getString(3), rs.getString(4)), actorId, key);
        if (!existing.isEmpty()) {
            Idempotency record = existing.getFirst();
            if (!record.requestHash().equals(requestHash)) {
                throw new AdminManagementException(IDEMPOTENCY_CONFLICT,
                        "Idempotency key is bound to another configuration change");
            }
            if (!"SUCCEEDED".equals(record.status()) || record.savedResult() == null) {
                throw new AdminManagementException(IDEMPOTENCY_IN_PROGRESS,
                        "Configuration change is already in progress");
            }
            return read(record.savedResult());
        }

        Settings before = current();
        jdbc.update("""
                INSERT INTO idempotency_records
                    (actor_id,operation,idempotency_key,resource_id,draft_version,request_hash,status)
                VALUES (?,'SYSTEM_CONFIG_UPDATE',?,?,NULL,?,'PROCESSING')
                """, actorId, key, CONFIGURATION_TARGET_ID, requestHash);
        long idempotencyId = jdbc.queryForObject("""
                SELECT id FROM idempotency_records
                 WHERE actor_id=? AND operation='SYSTEM_CONFIG_UPDATE' AND idempotency_key=?
                """, Long.class, actorId, key);
        String result = write(requested);
        jdbc.update("""
                INSERT INTO admin_audit_logs
                    (actor_id,actor_kind,actor_label,operation_id,action,target_type,target_id,
                     before_summary,after_summary,reason,idempotency_record_id,request_key)
                VALUES (?,'USER',NULL,?,'SYSTEM_CONFIGURATION_UPDATED','SYSTEM_CONFIGURATION',
                        ?,CAST(? AS JSON),CAST(? AS JSON),?,?,?)
                """, actorId, UUID.randomUUID().toString(), CONFIGURATION_TARGET_ID,
                write(before), result, normalizedReason, idempotencyId, key);
        if (jdbc.update("""
                UPDATE idempotency_records
                   SET status='SUCCEEDED',saved_result=CAST(? AS JSON),completed_at=CURRENT_TIMESTAMP(3)
                 WHERE id=? AND status='PROCESSING'
                """, result, idempotencyId) != 1) {
            throw new AdminManagementException(PERSISTENCE_CONFLICT,
                    "Configuration change could not be completed");
        }
        return requested;
    }

    private void lockAndVerifyAdministrator(long actorId) {
        jdbc.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, actorId);
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM users u
                JOIN user_roles ur ON ur.user_id=u.id
                JOIN roles r ON r.id=ur.role_id
                WHERE u.id=? AND u.status='ACTIVE'
                  AND r.role_key='SYSTEM_ADMIN' AND r.status='ACTIVE'
                """, Integer.class, actorId);
        if (count == null || count != 1) {
            throw new AdminManagementException(USER_STATE_CONFLICT,
                    "Administrator authority changed");
        }
    }

    static void validate(Settings value) {
        if (value == null) throw invalid("System configuration is required");
        String name = value.organizationName() == null ? "" : value.organizationName().trim();
        if (name.length() < 2 || name.length() > 100 || name.chars().anyMatch(Character::isISOControl)) {
            throw invalid("Organization name must contain 2-100 printable characters");
        }
        if (value.maxAttachmentsPerApplication() < 1 || value.maxAttachmentsPerApplication() > 100) {
            throw invalid("Application attachment limit must be between 1 and 100");
        }
        if (value.maxAttachmentsPerExpense() < 1
                || value.maxAttachmentsPerExpense() > value.maxAttachmentsPerApplication()) {
            throw invalid("Expense attachment limit must be between 1 and the application limit");
        }
        if (value.maxAttachmentTotalBytes() < 10L * 1024 * 1024
                || value.maxAttachmentTotalBytes() > 1024L * 1024 * 1024) {
            throw invalid("Application attachment total must be between 10 MB and 1 GB");
        }
    }

    private Settings read(String value) {
        try {
            return json.readValue(value, Settings.class);
        } catch (JsonProcessingException ex) {
            throw new AdminManagementException(PERSISTENCE_CONFLICT,
                    "Saved configuration result is invalid");
        }
    }

    private String write(Settings value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new AdminManagementException(PERSISTENCE_CONFLICT,
                    "System configuration could not be serialized");
        }
    }

    private static String required(String value, int max, String message) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > max) {
            throw invalid(message);
        }
        return normalized;
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static AdminManagementException invalid(String message) {
        return new AdminManagementException(INVALID_QUERY, message);
    }

    public record Settings(String organizationName, boolean registrationEnabled,
                           int maxAttachmentsPerApplication, int maxAttachmentsPerExpense,
                           long maxAttachmentTotalBytes) {
        public Settings {
            organizationName = organizationName == null ? null : organizationName.trim();
        }
        public static Settings defaults() {
            return new Settings("企业审批系统", true, DEFAULT_MAX_ATTACHMENTS,
                    DEFAULT_MAX_ATTACHMENTS_PER_EXPENSE, DEFAULT_MAX_ATTACHMENT_TOTAL_BYTES);
        }
    }

    private record Idempotency(long id, String requestHash, String status, String savedResult) { }
}
