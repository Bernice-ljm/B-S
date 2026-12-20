package edu.zju.approval.notification;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class InAppNotificationWriter implements NotificationPublisher {
    private final JdbcTemplate jdbc;

    public InAppNotificationWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void taskAssigned(long recipientId, long applicationId, long taskId) {
        insert(recipientId, "TASK:" + taskId, NotificationType.TASK_ASSIGNED, applicationId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void applicationEvent(long recipientId, long applicationId, NotificationType type,
                                 String idempotencyKey) {
        if (type == NotificationType.TASK_ASSIGNED || type == NotificationType.TASK_DELEGATED
                || type == NotificationType.DELEGATION_CREATED || type == NotificationType.DELEGATION_REVOKED) {
            throw new IllegalArgumentException("task assignment notifications require a task id");
        }
        insert(recipientId, "APP:" + applicationId + ":" + type.name() + ":" + digest(idempotencyKey),
                type, applicationId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void delegationEvent(long recipientId, long delegationId, NotificationType type) {
        if (type != NotificationType.DELEGATION_CREATED && type != NotificationType.DELEGATION_REVOKED) {
            throw new IllegalArgumentException("delegation notification type is invalid");
        }
        if (recipientId <= 0 || delegationId <= 0) {
            throw new IllegalArgumentException("delegation notification identity is invalid");
        }
        jdbc.update("INSERT INTO notifications(recipient_id,event_key,notification_type,application_id,delegation_id) "
                        + "VALUES(?,?,?,NULL,?) ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id)",
                recipientId, "DELEGATION:" + delegationId + ":" + type.name(), type.name(), delegationId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void taskDelegated(long recipientId, long applicationId, long taskId, long delegationId) {
        if (delegationId <= 0) throw new IllegalArgumentException("delegation id is invalid");
        insert(recipientId, "DELEGATED_TASK:" + delegationId + ":" + taskId,
                NotificationType.TASK_DELEGATED, applicationId);
    }

    private void insert(long recipientId, String eventKey, NotificationType type, long applicationId) {
        if (recipientId <= 0 || applicationId <= 0 || eventKey.length() > 120) {
            throw new IllegalArgumentException("notification identity is invalid");
        }
        jdbc.update("INSERT INTO notifications(recipient_id,event_key,notification_type,application_id) "
                        + "VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id)",
                recipientId, eventKey, type.name(), applicationId);
    }

    private static String digest(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("idempotency key is required");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
