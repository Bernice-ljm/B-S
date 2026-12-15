package edu.zju.approval.statistics;

import edu.zju.approval.admin.AdminManagementException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static edu.zju.approval.admin.AdminManagementException.Reason.INVALID_QUERY;
import static edu.zju.approval.admin.AdminManagementException.Reason.USER_STATE_CONFLICT;
import static edu.zju.approval.statistics.AdminStatisticsModels.*;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class AdminStatisticsService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    static final List<String> TYPES = List.of("PROCUREMENT", "TRAVEL", "REIMBURSEMENT", "CUSTOM");
    static final List<String> STATUSES = List.of("DRAFT", "IN_APPROVAL", "APPROVED", "REJECTED", "WITHDRAWN");

    private final JdbcTemplate jdbc;

    public AdminStatisticsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public StatisticsResponse statistics(long actorId, LocalDate from, LocalDate to) {
        validateRange(from, to);
        verifyAdmin(actorId);

        var applicationFilter = filter("a", from, to);
        var overview = queryOne("""
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(a.status='DRAFT'),0) AS draft_count,
                       COALESCE(SUM(a.status='IN_APPROVAL'),0) AS in_approval_count,
                       COALESCE(SUM(a.status='APPROVED'),0) AS approved_count,
                       COALESCE(SUM(a.status='REJECTED'),0) AS rejected_count,
                       COALESCE(SUM(a.status='WITHDRAWN'),0) AS withdrawn_count
                  FROM applications a
                """ + applicationFilter.sql,
                (rs, row) -> new ApplicationOverview(rs.getLong("total"), rs.getLong("draft_count"),
                        rs.getLong("in_approval_count"), rs.getLong("approved_count"),
                        rs.getLong("rejected_count"), rs.getLong("withdrawn_count")),
                applicationFilter.args);

        var typeCounts = completeCounts(TYPES, jdbc.query("""
                SELECT a.application_type AS dimension_key, COUNT(*) AS item_count
                  FROM applications a
                """ + applicationFilter.sql + " GROUP BY a.application_type ORDER BY a.application_type",
                (rs, row) -> new DimensionCount(rs.getString("dimension_key"), rs.getLong("item_count")),
                applicationFilter.args));

        var statusCounts = completeCounts(STATUSES, jdbc.query("""
                SELECT a.status AS dimension_key, COUNT(*) AS item_count
                  FROM applications a
                """ + applicationFilter.sql + " GROUP BY a.status ORDER BY a.status",
                (rs, row) -> new DimensionCount(rs.getString("dimension_key"), rs.getLong("item_count")),
                applicationFilter.args));

        var taskFilter = filter("a", from, to);
        var tasks = queryOne("""
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(t.status='PENDING'),0) AS pending_count,
                       COALESCE(SUM(t.status='APPROVED'),0) AS approved_count,
                       COALESCE(SUM(t.status='REJECTED'),0) AS rejected_count,
                       COALESCE(SUM(t.status='CANCELLED'),0) AS cancelled_count
                  FROM workflow_node_tasks t
                  JOIN workflow_instance_nodes n ON n.id=t.node_id
                  JOIN workflow_instances i ON i.id=n.instance_id
                  JOIN applications a ON a.id=i.application_id
                """ + taskFilter.sql,
                (rs, row) -> {
                    long approved = rs.getLong("approved_count");
                    long rejected = rs.getLong("rejected_count");
                    return new ApprovalTaskOverview(rs.getLong("total"), rs.getLong("pending_count"),
                            approved, rejected, rs.getLong("cancelled_count"), approved + rejected);
                }, taskFilter.args);

        var departmentJoin = joinFilter(from, to);
        var departments = jdbc.query("""
                SELECT d.id, d.department_code, d.name,
                       COUNT(a.id) AS total,
                       COALESCE(SUM(a.status='IN_APPROVAL'),0) AS in_approval_count,
                       COALESCE(SUM(a.status='APPROVED'),0) AS approved_count,
                       COALESCE(SUM(a.status='REJECTED'),0) AS rejected_count,
                       COALESCE(SUM(a.status='WITHDRAWN'),0) AS withdrawn_count,
                       COALESCE(SUM(CASE WHEN a.status='APPROVED' THEN a.total_amount_minor ELSE 0 END),0)
                           AS approved_amount_minor
                  FROM departments d
                  LEFT JOIN applications a ON a.department_id=d.id
                """ + departmentJoin.sql + " GROUP BY d.id,d.department_code,d.name ORDER BY d.name,d.id",
                (rs, row) -> new DepartmentStatistics(rs.getLong("id"), rs.getString("department_code"),
                        rs.getString("name"), rs.getLong("total"), rs.getLong("in_approval_count"),
                        rs.getLong("approved_count"), rs.getLong("rejected_count"),
                        rs.getLong("withdrawn_count"),
                        rs.getBigDecimal("approved_amount_minor").toBigIntegerExact().toString()),
                departmentJoin.args);

        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        LocalDate trendFrom = from == null ? YearMonth.from(today).minusMonths(11).atDay(1) : from;
        LocalDate trendTo = to == null ? today : to;
        var trendFilter = filter("a", trendFrom, trendTo);
        var trendRows = jdbc.query("""
                SELECT DATE_FORMAT(a.submitted_at,'%Y-%m') AS month_key,
                       COUNT(*) AS total,
                       COALESCE(SUM(a.application_type='PROCUREMENT'),0) AS procurement_count,
                       COALESCE(SUM(a.application_type='TRAVEL'),0) AS travel_count,
                       COALESCE(SUM(a.application_type='REIMBURSEMENT'),0) AS reimbursement_count,
                       COALESCE(SUM(a.application_type='CUSTOM'),0) AS custom_count
                  FROM applications a
                """ + trendFilter.sql
                        + " GROUP BY DATE_FORMAT(a.submitted_at,'%Y-%m') ORDER BY month_key",
                (rs, row) -> new MonthlyTrend(rs.getString("month_key"), rs.getLong("total"),
                        rs.getLong("procurement_count"), rs.getLong("travel_count"),
                        rs.getLong("reimbursement_count"), rs.getLong("custom_count")),
                trendFilter.args);

        return new StatisticsResponse(
                new StatisticsScope(from, to, trendFrom, trendTo, "submitted_at",
                        "applications.department_id", from == null),
                overview, typeCounts, statusCounts, tasks, List.copyOf(departments),
                completeMonths(trendFrom, trendTo, trendRows));
    }

    static void validateRange(LocalDate from, LocalDate to) {
        if ((from == null) != (to == null)) {
            throw fail(INVALID_QUERY, "Both from and to are required when filtering by date");
        }
        if (from != null && (from.isAfter(to)
                || YearMonth.from(to).isAfter(YearMonth.from(from).plusMonths(23)))) {
            throw fail(INVALID_QUERY, "Statistics date range must be ordered and no longer than 24 months");
        }
    }

    static List<DimensionCount> completeCounts(List<String> keys, List<DimensionCount> rows) {
        Map<String, Long> counts = new LinkedHashMap<>();
        rows.forEach(row -> counts.put(row.key(), row.count()));
        return keys.stream().map(key -> new DimensionCount(key, counts.getOrDefault(key, 0L))).toList();
    }

    static List<MonthlyTrend> completeMonths(LocalDate from, LocalDate to, List<MonthlyTrend> rows) {
        Map<String, MonthlyTrend> values = new LinkedHashMap<>();
        rows.forEach(row -> values.put(row.month(), row));
        var result = new ArrayList<MonthlyTrend>();
        YearMonth current = YearMonth.from(from);
        YearMonth last = YearMonth.from(to);
        while (!current.isAfter(last)) {
            String key = current.toString();
            result.add(values.getOrDefault(key, new MonthlyTrend(key, 0, 0, 0, 0, 0)));
            current = current.plusMonths(1);
        }
        return List.copyOf(result);
    }

    private void verifyAdmin(long actorId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM users u
                  JOIN user_roles ur ON ur.user_id=u.id
                  JOIN roles r ON r.id=ur.role_id
                 WHERE u.id=? AND u.status='ACTIVE'
                   AND r.role_key='SYSTEM_ADMIN' AND r.status='ACTIVE'
                """, Integer.class, actorId);
        if (count == null || count != 1) {
            throw fail(USER_STATE_CONFLICT, "Administrator authority changed");
        }
    }

    private <T> T queryOne(String sql, org.springframework.jdbc.core.RowMapper<T> mapper, Object[] args) {
        return jdbc.query(sql, mapper, args).stream().findFirst()
                .orElseThrow(() -> fail(USER_STATE_CONFLICT, "Statistics query returned no aggregate row"));
    }

    private static Filter filter(String alias, LocalDate from, LocalDate to) {
        if (from == null) return new Filter("", new Object[0]);
        return new Filter(" WHERE " + alias + ".submitted_at>=? AND " + alias + ".submitted_at<?",
                timestamps(from, to));
    }

    private static Filter joinFilter(LocalDate from, LocalDate to) {
        if (from == null) return new Filter("", new Object[0]);
        return new Filter(" AND a.submitted_at>=? AND a.submitted_at<?", timestamps(from, to));
    }

    private static Object[] timestamps(LocalDate from, LocalDate to) {
        return new Object[]{Timestamp.valueOf(from.atStartOfDay()), Timestamp.valueOf(to.plusDays(1).atStartOfDay())};
    }

    private static AdminManagementException fail(AdminManagementException.Reason reason, String message) {
        return new AdminManagementException(reason, message);
    }

    private record Filter(String sql, Object[] args) { }
}
