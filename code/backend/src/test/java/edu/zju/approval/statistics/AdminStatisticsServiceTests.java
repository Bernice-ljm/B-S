package edu.zju.approval.statistics;

import edu.zju.approval.admin.AdminManagementException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;

import static edu.zju.approval.statistics.AdminStatisticsModels.DimensionCount;
import static edu.zju.approval.statistics.AdminStatisticsModels.MonthlyTrend;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

class AdminStatisticsServiceTests {
    @Test
    void requiresBothDateBoundariesBeforeReadingTheDatabase() {
        var jdbc = mock(JdbcTemplate.class);
        var service = new AdminStatisticsService(jdbc);

        assertThatThrownBy(() -> service.statistics(7, LocalDate.of(2026, 1, 1), null))
                .isInstanceOf(AdminManagementException.class)
                .extracting(error -> ((AdminManagementException) error).reason())
                .isEqualTo(AdminManagementException.Reason.INVALID_QUERY);
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsReversedAndOverlongDateRanges() {
        assertThatThrownBy(() -> AdminStatisticsService.validateRange(
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 31)))
                .isInstanceOf(AdminManagementException.class);
        assertThatThrownBy(() -> AdminStatisticsService.validateRange(
                LocalDate.of(2024, 1, 1), LocalDate.of(2026, 1, 2)))
                .isInstanceOf(AdminManagementException.class);
    }

    @Test
    void rejectsAnActorWhoseAdministratorAuthorityIsNotCurrentlyActive() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(7L))).thenReturn(0);

        assertThatThrownBy(() -> new AdminStatisticsService(jdbc).statistics(7, null, null))
                .isInstanceOf(AdminManagementException.class)
                .extracting(error -> ((AdminManagementException) error).reason())
                .isEqualTo(AdminManagementException.Reason.USER_STATE_CONFLICT);
    }

    @Test
    void fillsMissingDimensionsWithStableZeroValues() {
        var counts = AdminStatisticsService.completeCounts(
                List.of("PROCUREMENT", "TRAVEL", "REIMBURSEMENT"),
                List.of(new DimensionCount("TRAVEL", 3)));

        assertThat(counts).containsExactly(
                new DimensionCount("PROCUREMENT", 0),
                new DimensionCount("TRAVEL", 3),
                new DimensionCount("REIMBURSEMENT", 0));
    }

    @Test
    void fillsMissingTrendMonthsWithoutInventingActivity() {
        var trends = AdminStatisticsService.completeMonths(
                LocalDate.of(2026, 1, 10), LocalDate.of(2026, 3, 5),
                List.of(new MonthlyTrend("2026-02", 4, 1, 2, 1, 0)));

        assertThat(trends).containsExactly(
                new MonthlyTrend("2026-01", 0, 0, 0, 0, 0),
                new MonthlyTrend("2026-02", 4, 1, 2, 1, 0),
                new MonthlyTrend("2026-03", 0, 0, 0, 0, 0));
    }
}
