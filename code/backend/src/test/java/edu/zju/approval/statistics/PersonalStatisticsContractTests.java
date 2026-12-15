package edu.zju.approval.statistics;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;

import static edu.zju.approval.statistics.AdminStatisticsModels.DimensionCount;
import static org.assertj.core.api.Assertions.assertThat;

class PersonalStatisticsContractTests {
    @Test
    void applicationStatisticsAreAlwaysScopedToTheAuthenticatedApplicant() {
        assertThat(PersonalStatisticsService.APPLICATION_OVERVIEW_SQL)
                .contains("a.applicant_id=?")
                .contains("a.submitted_at IS NOT NULL")
                .contains("a.status='DRAFT'")
                .contains("a.status='APPROVED'")
                .doesNotContain("department_id=?");
    }

    @Test
    void pendingStatisticsUseTheSameEffectiveTaskChainAsTheWorkbench() {
        assertThat(PersonalStatisticsService.PENDING_SCOPE)
                .contains("t.assignee_id=?")
                .contains("t.status='PENDING'")
                .contains("t.acted_at IS NULL")
                .contains("n.status='PENDING'")
                .contains("i.status='PENDING'")
                .contains("a.status='IN_APPROVAL'")
                .contains("i.current_node_id=n.id")
                .doesNotContain("department_id");
    }

    @Test
    void handledStatisticsCountOnlyTasksActuallyHandledByTheCurrentAssignee() {
        assertThat(PersonalStatisticsService.HANDLED_SCOPE)
                .contains("t.assignee_id=?")
                .contains("t.status IN ('APPROVED','REJECTED')")
                .contains("t.acted_at IS NOT NULL")
                .doesNotContain("a.status IN")
                .doesNotContain("department_id");
    }

    @Test
    void missingApplicationTypesAreReturnedAsStableZeroes() {
        assertThat(PersonalStatisticsService.completeTypes(
                List.of(new DimensionCount("TRAVEL", 2))))
                .containsExactly(
                        new DimensionCount("PROCUREMENT", 0),
                        new DimensionCount("TRAVEL", 2),
                        new DimensionCount("REIMBURSEMENT", 0),
                        new DimensionCount("CUSTOM", 0));
    }

    @Test
    void personalEndpointAcceptsNoClientIdentityOrDepartmentScope() throws Exception {
        RequestMapping mapping = PersonalStatisticsController.class.getAnnotation(RequestMapping.class);
        var method = PersonalStatisticsController.class.getDeclaredMethod("statistics");

        assertThat(mapping.value()).containsExactly("/api/statistics/me");
        assertThat(method.getAnnotation(GetMapping.class)).isNotNull();
        assertThat(method.getParameterCount()).isZero();
    }
}
