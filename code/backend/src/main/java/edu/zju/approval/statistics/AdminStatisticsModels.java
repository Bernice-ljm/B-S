package edu.zju.approval.statistics;

import java.time.LocalDate;
import java.util.List;

public final class AdminStatisticsModels {
    private AdminStatisticsModels() { }

    public record StatisticsResponse(
            StatisticsScope scope,
            ApplicationOverview applications,
            List<DimensionCount> applicationTypes,
            List<DimensionCount> applicationStatuses,
            ApprovalTaskOverview approvalTasks,
            List<DepartmentStatistics> departments,
            List<MonthlyTrend> monthlyTrend) { }

    public record StatisticsScope(
            LocalDate from,
            LocalDate to,
            LocalDate trendFrom,
            LocalDate trendTo,
            String dateField,
            String departmentBasis,
            boolean draftsIncluded) { }

    public record ApplicationOverview(
            long total,
            long draft,
            long inApproval,
            long approved,
            long rejected,
            long withdrawn) { }

    public record DimensionCount(String key, long count) { }

    public record ApprovalTaskOverview(
            long total,
            long pending,
            long approved,
            long rejected,
            long cancelled,
            long handled) { }

    public record DepartmentStatistics(
            long departmentId,
            String departmentCode,
            String departmentName,
            long total,
            long inApproval,
            long approved,
            long rejected,
            long withdrawn,
            String approvedAmountMinor) { }

    public record MonthlyTrend(
            String month,
            long total,
            long procurement,
            long travel,
            long reimbursement,
            long custom) { }
}
