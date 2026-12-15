package edu.zju.approval.statistics;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static edu.zju.approval.statistics.AdminStatisticsModels.DimensionCount;
import static edu.zju.approval.statistics.PersonalStatisticsModels.*;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class PersonalStatisticsService {
    static final List<String> TYPES = List.of("PROCUREMENT", "TRAVEL", "REIMBURSEMENT", "CUSTOM");

    static final String APPLICATION_OVERVIEW_SQL = """
            SELECT COUNT(*) AS total,
                   COALESCE(SUM(a.status='DRAFT'),0) AS draft_count,
                   COALESCE(SUM(a.submitted_at IS NOT NULL),0) AS submitted_count,
                   COALESCE(SUM(a.status='IN_APPROVAL'),0) AS in_approval_count,
                   COALESCE(SUM(a.status='APPROVED'),0) AS approved_count,
                   COALESCE(SUM(a.status='REJECTED'),0) AS rejected_count,
                   COALESCE(SUM(a.status='WITHDRAWN'),0) AS withdrawn_count
              FROM applications a
             WHERE a.applicant_id=?
            """;

    static final String PENDING_SCOPE = """
            FROM workflow_node_tasks t
            JOIN workflow_instance_nodes n ON n.id=t.node_id
            JOIN workflow_instances i ON i.id=n.instance_id
            JOIN applications a ON a.id=i.application_id
            WHERE t.assignee_id=? AND t.status='PENDING' AND t.acted_at IS NULL
              AND n.status='PENDING' AND i.status='PENDING'
              AND a.status='IN_APPROVAL' AND i.current_node_id=n.id
            """;

    static final String HANDLED_SCOPE = """
            FROM workflow_node_tasks t
            JOIN workflow_instance_nodes n ON n.id=t.node_id
            JOIN workflow_instances i ON i.id=n.instance_id
            JOIN applications a ON a.id=i.application_id
            WHERE t.assignee_id=? AND t.status IN ('APPROVED','REJECTED')
              AND t.acted_at IS NOT NULL
            """;

    private final JdbcTemplate jdbc;

    public PersonalStatisticsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public PersonalStatisticsResponse statistics(long actorId) {
        var applications = jdbc.query(APPLICATION_OVERVIEW_SQL, (rs, row) -> {
            long approved = rs.getLong("approved_count");
            return new PersonalApplicationOverview(
                    rs.getLong("total"), rs.getLong("draft_count"), rs.getLong("submitted_count"),
                    rs.getLong("in_approval_count"), approved, approved,
                    rs.getLong("rejected_count"), rs.getLong("withdrawn_count"));
        }, actorId).stream().findFirst().orElseThrow();

        var applicationTypes = completeTypes(jdbc.query("""
                SELECT a.application_type AS dimension_key, COUNT(*) AS item_count
                  FROM applications a
                 WHERE a.applicant_id=?
                 GROUP BY a.application_type ORDER BY a.application_type
                """, PersonalStatisticsService::dimension, actorId));

        var applicationStatuses = AdminStatisticsService.completeCounts(
                AdminStatisticsService.STATUSES, jdbc.query("""
                        SELECT a.status AS dimension_key, COUNT(*) AS item_count
                          FROM applications a
                         WHERE a.applicant_id=?
                         GROUP BY a.status ORDER BY a.status
                        """, PersonalStatisticsService::dimension, actorId));

        long pendingTotal = jdbc.queryForObject("SELECT COUNT(*) " + PENDING_SCOPE, Long.class, actorId);
        var pendingTypes = completeTypes(jdbc.query("""
                SELECT a.application_type AS dimension_key, COUNT(*) AS item_count
                """ + PENDING_SCOPE + " GROUP BY a.application_type ORDER BY a.application_type",
                PersonalStatisticsService::dimension, actorId));
        var pendingNodes = jdbc.query("""
                SELECT n.node_name AS dimension_key, COUNT(*) AS item_count
                """ + PENDING_SCOPE + " GROUP BY n.node_name ORDER BY n.node_name",
                PersonalStatisticsService::dimension, actorId);

        var handled = jdbc.query("""
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(t.status='APPROVED'),0) AS approved_count,
                       COALESCE(SUM(t.status='REJECTED'),0) AS rejected_count
                """ + HANDLED_SCOPE, (rs, row) -> new long[]{
                        rs.getLong("total"), rs.getLong("approved_count"), rs.getLong("rejected_count")
                }, actorId).stream().findFirst().orElseThrow();
        var handledTypes = completeTypes(jdbc.query("""
                SELECT a.application_type AS dimension_key, COUNT(*) AS item_count
                """ + HANDLED_SCOPE + " GROUP BY a.application_type ORDER BY a.application_type",
                PersonalStatisticsService::dimension, actorId));

        return new PersonalStatisticsResponse(applications, applicationTypes, applicationStatuses,
                new PersonalPendingTaskOverview(pendingTotal, pendingTypes, List.copyOf(pendingNodes)),
                new PersonalHandledTaskOverview(handled[0], handled[1], handled[2], handledTypes));
    }

    static List<DimensionCount> completeTypes(List<DimensionCount> rows) {
        return AdminStatisticsService.completeCounts(TYPES, rows);
    }

    private static DimensionCount dimension(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new DimensionCount(rs.getString("dimension_key"), rs.getLong("item_count"));
    }
}
