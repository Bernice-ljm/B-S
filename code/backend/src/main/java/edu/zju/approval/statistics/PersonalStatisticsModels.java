package edu.zju.approval.statistics;

import java.util.List;

public final class PersonalStatisticsModels {
    private PersonalStatisticsModels() { }

    public record PersonalStatisticsResponse(
            PersonalApplicationOverview applications,
            List<AdminStatisticsModels.DimensionCount> applicationTypes,
            List<AdminStatisticsModels.DimensionCount> applicationStatuses,
            PersonalPendingTaskOverview pendingTasks,
            PersonalHandledTaskOverview handledTasks) { }

    public record PersonalApplicationOverview(
            long total,
            long draft,
            long submitted,
            long inApproval,
            long approved,
            long completed,
            long rejected,
            long withdrawn) { }

    public record PersonalPendingTaskOverview(
            long total,
            List<AdminStatisticsModels.DimensionCount> applicationTypes,
            List<AdminStatisticsModels.DimensionCount> nodes) { }

    public record PersonalHandledTaskOverview(
            long total,
            long approved,
            long rejected,
            List<AdminStatisticsModels.DimensionCount> applicationTypes) { }
}
