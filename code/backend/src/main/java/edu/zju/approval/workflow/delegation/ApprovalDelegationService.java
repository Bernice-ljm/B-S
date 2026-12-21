package edu.zju.approval.workflow.delegation;

import static edu.zju.approval.workflow.delegation.DelegationException.Reason;

import edu.zju.approval.notification.NotificationPublisher;
import edu.zju.approval.notification.NotificationType;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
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
public class ApprovalDelegationService {

  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final NotificationPublisher notifications;

  @Autowired
  public ApprovalDelegationService(
    JdbcTemplate jdbc,
    NotificationPublisher notifications
  ) {
    this(jdbc, Clock.systemUTC(), notifications);
  }

  ApprovalDelegationService(JdbcTemplate jdbc, Clock clock) {
    this(jdbc, clock, NotificationPublisher.noop());
  }

  ApprovalDelegationService(
    JdbcTemplate jdbc,
    Clock clock,
    NotificationPublisher notifications
  ) {
    this.jdbc = jdbc;
    this.clock = clock;
    this.notifications = notifications;
  }

  @Transactional
  public DelegationModels.View create(
    long actorId,
    DelegationModels.Create command
  ) {
    Instant now = clock.instant();
    if (
      command == null ||
      command.startsAt() == null ||
      command.endsAt() == null ||
      command.reason() == null ||
      command.reason().isBlank() ||
      command.reason().length() > 1000 ||
      !command.startsAt().isBefore(command.endsAt()) ||
      command.startsAt().isBefore(now.minus(Duration.ofMinutes(1))) ||
      Duration.between(command.startsAt(), command.endsAt()).compareTo(
        Duration.ofDays(366)
      ) >
      0
    ) {
      throw fail(Reason.INVALID_REQUEST, "delegation period is invalid");
    }
    if (actorId == command.delegateId()) throw fail(
      Reason.INVALID_REQUEST,
      "self delegation is forbidden"
    );
    var owner = user(actorId, true);
    var delegate = user(command.delegateId(), true);
    if (owner.departmentId != delegate.departmentId) {
      throw fail(
        Reason.INVALID_REQUEST,
        "delegate must belong to the same department"
      );
    }
    Integer eligible = jdbc.queryForObject(
      """
      SELECT COUNT(*) FROM position_assignments pa
      JOIN approval_positions p ON p.id=pa.position_id
      WHERE pa.user_id=? AND pa.ended_at IS NULL AND p.status='ACTIVE'
        AND p.department_id=? AND p.effective_from<=UTC_TIMESTAMP(3)
        AND (p.effective_to IS NULL OR p.effective_to>UTC_TIMESTAMP(3))
      """,
      Integer.class,
      command.delegateId(),
      owner.departmentId
    );
    if (eligible == null || eligible == 0) throw fail(
      Reason.INVALID_REQUEST,
      "delegate is not an active approver"
    );
    Integer actorIsDelegate = jdbc.queryForObject(
      """
      SELECT COUNT(*) FROM approval_delegations
      WHERE delegate_id=? AND status='ACTIVE' AND starts_at<? AND ends_at>?
      """,
      Integer.class,
      actorId,
      Timestamp.from(command.endsAt()),
      Timestamp.from(command.startsAt())
    );
    if (actorIsDelegate != null && actorIsDelegate > 0) {
      throw fail(
        Reason.CONFLICT,
        "a delegate cannot create a further delegation"
      );
    }
    Integer delegateHasDelegation = jdbc.queryForObject(
      """
      SELECT COUNT(*) FROM approval_delegations
      WHERE delegator_id=? AND status='ACTIVE' AND starts_at<? AND ends_at>?
      """,
      Integer.class,
      command.delegateId(),
      Timestamp.from(command.endsAt()),
      Timestamp.from(command.startsAt())
    );
    if (delegateHasDelegation != null && delegateHasDelegation > 0) {
      throw fail(Reason.CONFLICT, "delegation chains and cycles are forbidden");
    }
    Integer overlaps = jdbc.queryForObject(
      """
      SELECT COUNT(*) FROM approval_delegations
      WHERE delegator_id=? AND status='ACTIVE' AND starts_at<? AND ends_at>?
      """,
      Integer.class,
      actorId,
      Timestamp.from(command.endsAt()),
      Timestamp.from(command.startsAt())
    );
    if (overlaps != null && overlaps > 0) throw fail(
      Reason.CONFLICT,
      "delegation period overlaps an active delegation"
    );
    jdbc.update(
      """
      INSERT INTO approval_delegations(delegator_id,delegate_id,department_id,starts_at,ends_at,reason)
      VALUES(?,?,?,?,?,?)
      """,
      actorId,
      command.delegateId(),
      owner.departmentId,
      Timestamp.from(command.startsAt()),
      Timestamp.from(command.endsAt()),
      command.reason().trim()
    );
    Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    notifications.delegationEvent(
      command.delegateId(),
      id,
      NotificationType.DELEGATION_CREATED
    );
    if (!command.startsAt().isAfter(now)) {
      jdbc.update(
        """
        UPDATE workflow_node_tasks t
        JOIN workflow_instance_nodes n ON n.id=t.node_id
        JOIN workflow_instances i ON i.id=n.instance_id
        JOIN applications a ON a.id=i.application_id
        LEFT JOIN workflow_node_tasks existing
          ON existing.node_id=t.node_id AND existing.id<>t.id
         AND existing.assignee_id=? AND existing.status='PENDING'
        SET t.assignee_id=?,t.transferred_from_id=t.initial_assignee_id,t.delegation_id=?,t.updated_at=UTC_TIMESTAMP(3)
        WHERE t.initial_assignee_id=? AND t.assignee_id=t.initial_assignee_id AND t.status='PENDING'
          AND a.applicant_id<>?
          AND existing.id IS NULL
        """,
        command.delegateId(),
        command.delegateId(),
        id,
        actorId,
        command.delegateId()
      );
      var delegatedTasks = jdbc.query(
        """
        SELECT t.id,i.application_id FROM workflow_node_tasks t
        JOIN workflow_instance_nodes n ON n.id=t.node_id
        JOIN workflow_instances i ON i.id=n.instance_id
        WHERE t.delegation_id=? AND t.status='PENDING'
        ORDER BY t.id
        """,
        (rs, row) -> new DelegatedTask(rs.getLong(1), rs.getLong(2)),
        id
      );
      delegatedTasks.forEach(task ->
        notifications.taskDelegated(
          command.delegateId(),
          task.applicationId(),
          task.taskId(),
          id
        )
      );
    }
    return get(actorId, id);
  }

  @Transactional
  public DelegationModels.View revoke(long actorId, long id, String reason) {
    if (
      reason == null || reason.isBlank() || reason.length() > 1000
    ) throw fail(Reason.INVALID_REQUEST, "revocation reason is required");
    int changed = jdbc.update(
      """
      UPDATE approval_delegations SET status='REVOKED',revoked_reason=?,revoked_at=UTC_TIMESTAMP(3)
      WHERE id=? AND delegator_id=? AND status='ACTIVE'
      """,
      reason.trim(),
      id,
      actorId
    );
    if (changed != 1) throw fail(
      Reason.CONFLICT,
      "active delegation was not found"
    );
    jdbc.update(
      """
      UPDATE workflow_node_tasks SET assignee_id=initial_assignee_id,transferred_from_id=NULL,
          delegation_id=NULL,updated_at=UTC_TIMESTAMP(3)
      WHERE delegation_id=? AND status='PENDING'
      """,
      id
    );
    var result = get(actorId, id);
    notifications.delegationEvent(
      result.delegateId(),
      id,
      NotificationType.DELEGATION_REVOKED
    );
    return result;
  }

  @Transactional(readOnly = true)
  public List<DelegationModels.View> list(long actorId) {
    return jdbc.query(
      """
      SELECT id,delegator_id,delegate_id,department_id,starts_at,ends_at,status,reason,
             revoked_reason,created_at,revoked_at FROM approval_delegations
      WHERE delegator_id=? ORDER BY created_at DESC,id DESC
      """,
      (rs, n) -> view(rs),
      actorId
    );
  }

  @Transactional(readOnly = true)
  public List<DelegationModels.Candidate> candidates(long actorId) {
    var owner = user(actorId, false);
    return jdbc.query(
      """
      SELECT DISTINCT u.id,u.username,u.full_name FROM users u
      JOIN position_assignments pa ON pa.user_id=u.id AND pa.ended_at IS NULL
      JOIN approval_positions p ON p.id=pa.position_id AND p.status='ACTIVE'
      WHERE u.department_id=? AND u.status='ACTIVE' AND u.id<>?
        AND p.department_id=? AND p.effective_from<=UTC_TIMESTAMP(3)
        AND (p.effective_to IS NULL OR p.effective_to>UTC_TIMESTAMP(3))
      ORDER BY u.full_name,u.id
      """,
      (rs, n) ->
        new DelegationModels.Candidate(
          rs.getLong(1),
          rs.getString(2),
          rs.getString(3)
        ),
      owner.departmentId,
      actorId,
      owner.departmentId
    );
  }

  private DelegationModels.View get(long actorId, long id) {
    var values = jdbc.query(
      """
      SELECT id,delegator_id,delegate_id,department_id,starts_at,ends_at,status,reason,
             revoked_reason,created_at,revoked_at FROM approval_delegations
      WHERE id=? AND delegator_id=?
      """,
      (rs, n) -> view(rs),
      id,
      actorId
    );
    if (values.isEmpty()) throw fail(
      Reason.NOT_FOUND,
      "delegation was not found"
    );
    return values.getFirst();
  }

  private static DelegationModels.View view(java.sql.ResultSet rs)
    throws java.sql.SQLException {
    Timestamp revoked = rs.getTimestamp("revoked_at");
    return new DelegationModels.View(
      rs.getLong("id"),
      rs.getLong("delegator_id"),
      rs.getLong("delegate_id"),
      rs.getLong("department_id"),
      rs.getTimestamp("starts_at").toInstant(),
      rs.getTimestamp("ends_at").toInstant(),
      rs.getString("status"),
      rs.getString("reason"),
      rs.getString("revoked_reason"),
      rs.getTimestamp("created_at").toInstant(),
      revoked == null ? null : revoked.toInstant()
    );
  }

  private User user(long id, boolean lock) {
    var values = jdbc.query(
      "SELECT id,department_id,status FROM users WHERE id=?" +
        (lock ? " FOR UPDATE" : ""),
      (rs, n) -> new User(rs.getLong(1), rs.getLong(2), rs.getString(3)),
      id
    );
    if (
      values.isEmpty() ||
      !"ACTIVE".equals(values.getFirst().status) ||
      values.getFirst().departmentId <= 0
    ) throw fail(
      Reason.INVALID_REQUEST,
      "delegation user must be active and assigned to a department"
    );
    return values.getFirst();
  }

  private record User(long id, long departmentId, String status) {}

  private record DelegatedTask(long taskId, long applicationId) {}

  private static DelegationException fail(Reason reason, String message) {
    return new DelegationException(reason, message);
  }
}
