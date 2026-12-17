package edu.zju.approval.statistics;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

import static edu.zju.approval.statistics.AdminStatisticsModels.DimensionCount;
import static edu.zju.approval.statistics.AdminStatisticsModels.MonthlyTrend;
import static edu.zju.approval.statistics.DepartmentStatisticsException.Reason.ACCESS_DENIED;
import static edu.zju.approval.statistics.DepartmentStatisticsException.Reason.INVALID_QUERY;
import static edu.zju.approval.statistics.DepartmentStatisticsModels.*;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class DepartmentStatisticsService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    static final List<String> TYPES = List.of("PROCUREMENT", "TRAVEL", "REIMBURSEMENT", "CUSTOM");
    static final List<String> STATUSES = List.of("IN_APPROVAL", "APPROVED", "REJECTED", "WITHDRAWN");

    static final String AUTHORIZED_SCOPE_SQL = """
            SELECT d.id, d.department_code, d.name
              FROM users u
              JOIN user_roles ur ON ur.user_id=u.id
              JOIN roles r ON r.id=ur.role_id
              JOIN departments d ON d.id=u.department_id
             WHERE u.id=? AND u.status='ACTIVE'
               AND r.role_key='DEPARTMENT_MANAGER' AND r.status='ACTIVE'
               AND d.status='ACTIVE'
            """;

    private final JdbcTemplate jdbc;

    public DepartmentStatisticsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public DepartmentStatisticsResponse statistics(long actorId, LocalDate from, LocalDate to) {
        validateRange(from, to);
        DepartmentScope scope = authorizedScope(actorId);

        Filter applicationFilter = filter(scope.id(), from, to);
        Aggregate aggregate = jdbc.query("""
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(a.status='IN_APPROVAL'),0) AS in_approval_count,
                       COALESCE(SUM(a.status='APPROVED'),0) AS approved_count,
                       COALESCE(SUM(a.status='REJECTED'),0) AS rejected_count,
                       COALESCE(SUM(a.status='WITHDRAWN'),0) AS withdrawn_count,
                       COALESCE(SUM(CASE WHEN a.status='APPROVED'
                                         THEN COALESCE(a.total_amount_minor,0) ELSE 0 END),0)
                           AS approved_amount_minor
                  FROM applications a
                """ + applicationFilter.sql(), (rs, row) -> new Aggregate(
                        rs.getLong("total"), rs.getLong("in_approval_count"),
                        rs.getLong("approved_count"), rs.getLong("rejected_count"),
                        rs.getLong("withdrawn_count"),
                        rs.getBigDecimal("approved_amount_minor").toBigIntegerExact().toString()),
                applicationFilter.args()).stream().findFirst()
                .orElseThrow(() -> denied("Department statistics are unavailable"));

        List<DimensionCount> types = completeCounts(TYPES, jdbc.query("""
                SELECT a.application_type AS dimension_key, COUNT(*) AS item_count
                  FROM applications a
                """ + applicationFilter.sql()
                        + " GROUP BY a.application_type ORDER BY a.application_type",
                (rs, row) -> new DimensionCount(rs.getString("dimension_key"), rs.getLong("item_count")),
                applicationFilter.args()));

        List<DimensionCount> statuses = completeCounts(STATUSES, jdbc.query("""
                SELECT a.status AS dimension_key, COUNT(*) AS item_count
                  FROM applications a
                """ + applicationFilter.sql()
                        + " GROUP BY a.status ORDER BY a.status",
                (rs, row) -> new DimensionCount(rs.getString("dimension_key"), rs.getLong("item_count")),
                applicationFilter.args()));

        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        LocalDate trendFrom = from == null ? YearMonth.from(today).minusMonths(11).atDay(1) : from;
        LocalDate trendTo = to == null ? today : to;
        Filter trendFilter = filter(scope.id(), trendFrom, trendTo);
        List<MonthlyTrend> trendRows = jdbc.query("""
                SELECT DATE_FORMAT(a.submitted_at,'%Y-%m') AS month_key,
                       COUNT(*) AS total,
                       COALESCE(SUM(a.application_type='PROCUREMENT'),0) AS procurement_count,
                       COALESCE(SUM(a.application_type='TRAVEL'),0) AS travel_count,
                       COALESCE(SUM(a.application_type='REIMBURSEMENT'),0) AS reimbursement_count,
                       COALESCE(SUM(a.application_type='CUSTOM'),0) AS custom_count
                  FROM applications a
                """ + trendFilter.sql()
                        + " GROUP BY DATE_FORMAT(a.submitted_at,'%Y-%m') ORDER BY month_key",
                (rs, row) -> new MonthlyTrend(rs.getString("month_key"), rs.getLong("total"),
                        rs.getLong("procurement_count"), rs.getLong("travel_count"),
                        rs.getLong("reimbursement_count"), rs.getLong("custom_count")),
                trendFilter.args());

        return new DepartmentStatisticsResponse(
                new DepartmentStatisticsScope(scope.id(), scope.code(), scope.name(), from, to,
                        trendFrom, trendTo, "submitted_at", "applications.department_id", false, false),
                new DepartmentApplicationOverview(aggregate.total(), aggregate.inApproval(),
                        aggregate.approved(), aggregate.rejected(), aggregate.withdrawn()),
                types, statuses, aggregate.approvedAmountMinor(),
                AdminStatisticsService.completeMonths(trendFrom, trendTo, trendRows));
    }

    DepartmentScope authorizedScope(long actorId) {
        if (actorId <= 0) throw denied("Department statistics authority is required");
        List<DepartmentScope> rows = jdbc.query(AUTHORIZED_SCOPE_SQL,
                (rs, row) -> new DepartmentScope(rs.getLong("id"),
                        rs.getString("department_code"), rs.getString("name")), actorId);
        if (rows.size() != 1) throw denied("Department statistics authority is required");
        return rows.getFirst();
    }

    static void validateRange(LocalDate from, LocalDate to) {
        try {
            AdminStatisticsService.validateRange(from, to);
        } catch (RuntimeException exception) {
            throw new DepartmentStatisticsException(INVALID_QUERY, exception.getMessage());
        }
    }

    static List<DimensionCount> completeCounts(List<String> keys, List<DimensionCount> rows) {
        return AdminStatisticsService.completeCounts(keys, rows);
    }

    private static Filter filter(long departmentId, LocalDate from, LocalDate to) {
        if (from == null) {
            return new Filter(" WHERE a.department_id=? AND a.submitted_at IS NOT NULL",
                    new Object[]{departmentId});
        }
        return new Filter(" WHERE a.department_id=? AND a.submitted_at>=? AND a.submitted_at<?",
                new Object[]{departmentId, Timestamp.valueOf(from.atStartOfDay()),
                        Timestamp.valueOf(to.plusDays(1).atStartOfDay())});
    }

    private static DepartmentStatisticsException denied(String message) {
        return new DepartmentStatisticsException(ACCESS_DENIED, message);
    }

    record DepartmentScope(long id, String code, String name) { }
    private record Aggregate(long total, long inApproval, long approved, long rejected,
                             long withdrawn, String approvedAmountMinor) { }
    private record Filter(String sql, Object[] args) { }
}
