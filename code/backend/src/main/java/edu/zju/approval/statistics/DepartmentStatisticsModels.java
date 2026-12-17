package edu.zju.approval.statistics;

import java.time.LocalDate;
import java.util.List;

public final class DepartmentStatisticsModels {
    private DepartmentStatisticsModels() { }

    public record DepartmentStatisticsResponse(
            DepartmentStatisticsScope scope,
            DepartmentApplicationOverview applications,
            List<AdminStatisticsModels.DimensionCount> applicationTypes,
            List<AdminStatisticsModels.DimensionCount> applicationStatuses,
            String approvedAmountMinor,
            List<AdminStatisticsModels.MonthlyTrend> monthlyTrend) { }

    public record DepartmentStatisticsScope(
            long departmentId,
            String departmentCode,
            String departmentName,
            LocalDate from,
            LocalDate to,
            LocalDate trendFrom,
            LocalDate trendTo,
            String dateField,
            String departmentBasis,
            boolean draftsIncluded,
            boolean childDepartmentsIncluded) { }

    public record DepartmentApplicationOverview(
            long total,
            long inApproval,
            long approved,
            long rejected,
            long withdrawn) { }
}
