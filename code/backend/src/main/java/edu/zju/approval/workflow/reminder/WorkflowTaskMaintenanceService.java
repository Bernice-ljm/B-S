package edu.zju.approval.workflow.reminder;

import edu.zju.approval.notification.NotificationPublisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;

/** Applies active delegations and emits durable, idempotent overdue reminders. */
@Service
@ConditionalOnProperty(
    name = "app.persistence.enabled",
    havingValue = "true",
    matchIfMissing = true
)
public class WorkflowTaskMaintenanceService {
    private final JdbcTemplate jdbc;
    private final Duration timeout;
    private final Duration reminderInterval;
    private final Clock clock;
    private final NotificationPublisher notifications;

    @Autowired
    public WorkflowTaskMaintenanceService(
        JdbcTemplate jdbc,
        @Value("${app.workflow.task-timeout:24h}") Duration timeout,
        @Value("${app.workflow.reminder-interval:12h}") Duration reminderInterval,
        NotificationPublisher notifications
    ) {
        this(jdbc, timeout, reminderInterval, Clock.systemUTC(), notifications);
    }

    WorkflowTaskMaintenanceService(
        JdbcTemplate jdbc,
        Duration timeout,
        Duration reminderInterval,
        Clock clock
    ) {
        this(jdbc, timeout, reminderInterval, clock, NotificationPublisher.noop());
    }

    WorkflowTaskMaintenanceService(
        JdbcTemplate jdbc,
        Duration timeout,
        Duration reminderInterval,
        Clock clock,
        NotificationPublisher notifications
    ) {
        if (
            timeout.isNegative() ||
            timeout.isZero() ||
            reminderInterval.isNegative() ||
            reminderInterval.isZero()
        ) {
            throw new IllegalArgumentException(
                "workflow reminder durations must be positive"
            );
        }
        this.jdbc = jdbc;
        this.timeout = timeout;
        this.reminderInterval = reminderInterval;
        this.clock = clock;
        this.notifications = notifications;
    }

    @Scheduled(fixedDelayString = "${app.workflow.reminder-scan-delay-ms:60000}")
    @Transactional
    public void maintain() {
        var now = clock.instant();
        jdbc.update(
            "UPDATE approval_delegations SET status='EXPIRED' " +
                "WHERE status='ACTIVE' AND ends_at<=?",
            Timestamp.from(now)
        );
        jdbc.update(
            """
            UPDATE workflow_node_tasks t JOIN approval_delegations d ON d.id=t.delegation_id
            SET t.assignee_id=t.initial_assignee_id,t.transferred_from_id=NULL,
                    t.delegation_id=NULL,t.updated_at=?
            WHERE t.status='PENDING' AND d.status<>'ACTIVE'
            """,
            Timestamp.from(now)
        );
        jdbc.update(
            "UPDATE workflow_node_tasks SET due_at=TIMESTAMPADD(SECOND, ?, created_at) " +
                "WHERE status='PENDING' AND due_at IS NULL",
            timeout.toSeconds()
        );
        jdbc.update(
            """
            UPDATE workflow_node_tasks t
            JOIN approval_delegations d ON d.delegator_id=t.initial_assignee_id
                    AND d.status='ACTIVE' AND d.starts_at<=? AND d.ends_at>?
            JOIN workflow_instance_nodes n ON n.id=t.node_id
            JOIN workflow_instances i ON i.id=n.instance_id
            JOIN applications a ON a.id=i.application_id
            LEFT JOIN workflow_node_tasks existing
                ON existing.node_id=t.node_id AND existing.id<>t.id
              AND existing.assignee_id=d.delegate_id AND existing.status='PENDING'
            SET t.assignee_id=d.delegate_id,t.transferred_from_id=t.initial_assignee_id,
                    t.delegation_id=d.id,t.updated_at=?
            WHERE t.status='PENDING' AND t.delegation_id IS NULL
                AND t.assignee_id=t.initial_assignee_id
                AND a.applicant_id<>d.delegate_id
                AND existing.id IS NULL
            """,
            Timestamp.from(now),
            Timestamp.from(now),
            Timestamp.from(now)
        );
        var delegated = jdbc.query(
            """
            SELECT t.id,t.assignee_id,t.delegation_id,i.application_id
            FROM workflow_node_tasks t
            JOIN workflow_instance_nodes n ON n.id=t.node_id
            JOIN workflow_instances i ON i.id=n.instance_id
            WHERE t.status='PENDING' AND t.delegation_id IS NOT NULL
            ORDER BY t.id
            """,
            (rs, row) -> new Delegated(
                rs.getLong(1),
                rs.getLong(2),
                rs.getLong(3),
                rs.getLong(4)
            )
        );
        delegated.forEach(task -> notifications.taskDelegated(
            task.assignee,
            task.applicationId,
            task.id,
            task.delegationId
        ));

        var threshold = Timestamp.from(now.minus(reminderInterval));
        var due = jdbc.query(
            """
            SELECT t.id,t.assignee_id,t.reminder_count,t.due_at,i.application_id
            FROM workflow_node_tasks t
            JOIN workflow_instance_nodes n ON n.id=t.node_id
            JOIN workflow_instances i ON i.id=n.instance_id
            JOIN applications a ON a.id=i.application_id
            WHERE t.status='PENDING' AND n.status='PENDING' AND i.status='PENDING'
                AND a.status='IN_APPROVAL' AND t.due_at<=?
                AND (t.last_reminded_at IS NULL OR t.last_reminded_at<=?)
            ORDER BY t.due_at,t.id LIMIT 100 FOR UPDATE SKIP LOCKED
            """,
            (rs, row) -> new Due(
                rs.getLong(1),
                rs.getLong(2),
                rs.getInt(3),
                rs.getTimestamp(4),
                rs.getLong(5)
            ),
            Timestamp.from(now),
            threshold
        );
        for (var task : due) {
            int number = task.count + 1;
            int inserted = jdbc.update(
                """
                INSERT IGNORE INTO task_reminder_events(
                    task_id,reminder_no,recipient_id,due_at,sent_at
                ) VALUES(?,?,?,?,?)
                """,
                task.id,
                number,
                task.assignee,
                task.dueAt,
                Timestamp.from(now)
            );
            if (inserted != 1) {
                continue;
            }
            jdbc.update(
                "UPDATE workflow_node_tasks SET reminder_count=?,last_reminded_at=?," +
                    "updated_at=? WHERE id=? AND status='PENDING'",
                number,
                Timestamp.from(now),
                Timestamp.from(now),
                task.id
            );
            jdbc.update(
                """
                INSERT INTO notifications(
                    recipient_id,event_key,notification_type,application_id
                ) VALUES(?,?,'TASK_OVERDUE_REMINDER',?)
                ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id)
                """,
                task.assignee,
                "REMINDER:" + task.id + ":" + number,
                task.applicationId
            );
        }
    }

    private record Due(
        long id,
        long assignee,
        int count,
        Timestamp dueAt,
        long applicationId
    ) {}

    private record Delegated(
        long id,
        long assignee,
        long delegationId,
        long applicationId
    ) {}
}
