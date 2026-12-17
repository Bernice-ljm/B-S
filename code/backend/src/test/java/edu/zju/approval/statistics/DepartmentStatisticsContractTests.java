package edu.zju.approval.statistics;

import edu.zju.approval.auth.AuthenticatedUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static edu.zju.approval.statistics.AdminStatisticsModels.DimensionCount;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DepartmentStatisticsContractTests {
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authorizationUsesOnlyActiveRoleFormalDepartmentAndDepartmentStatus() {
        assertThat(DepartmentStatisticsService.AUTHORIZED_SCOPE_SQL)
                .contains("u.id=?")
                .contains("u.status='ACTIVE'")
                .contains("r.role_key='DEPARTMENT_MANAGER'")
                .contains("r.status='ACTIVE'")
                .contains("d.id=u.department_id")
                .contains("d.status='ACTIVE'")
                .doesNotContain("approval_positions")
                .doesNotContain("position_assignments")
                .doesNotContain("workflow_node_tasks")
                .doesNotContain("approval_logs");
    }

    @Test
    void ordinaryUserAndApprovalHistoryCannotProduceAnAuthorizedScope() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(eq(DepartmentStatisticsService.AUTHORIZED_SCOPE_SQL), any(org.springframework.jdbc.core.RowMapper.class), eq(17L)))
                .thenReturn(List.of());

        assertThatThrownBy(() -> new DepartmentStatisticsService(jdbc).authorizedScope(17))
                .isInstanceOf(DepartmentStatisticsException.class)
                .extracting(error -> ((DepartmentStatisticsException) error).reason())
                .isEqualTo(DepartmentStatisticsException.Reason.ACCESS_DENIED);
    }

    @Test
    void validatesDateBoundariesBeforeReadingAuthorizationData() {
        var jdbc = mock(JdbcTemplate.class);
        var service = new DepartmentStatisticsService(jdbc);

        assertThatThrownBy(() -> service.statistics(3, LocalDate.of(2026, 2, 1), null))
                .isInstanceOf(DepartmentStatisticsException.class)
                .extracting(error -> ((DepartmentStatisticsException) error).reason())
                .isEqualTo(DepartmentStatisticsException.Reason.INVALID_QUERY);
        verifyNoInteractions(jdbc);
    }

    @Test
    void returnsStableZeroDimensionsWithoutAddingDraftStatus() {
        assertThat(DepartmentStatisticsService.completeCounts(DepartmentStatisticsService.TYPES,
                List.of(new DimensionCount("TRAVEL", 2))))
                .containsExactly(
                        new DimensionCount("PROCUREMENT", 0),
                        new DimensionCount("TRAVEL", 2),
                        new DimensionCount("REIMBURSEMENT", 0),
                        new DimensionCount("CUSTOM", 0));
        assertThat(DepartmentStatisticsService.completeCounts(DepartmentStatisticsService.STATUSES,
                List.of(new DimensionCount("APPROVED", 1))))
                .containsExactly(
                        new DimensionCount("IN_APPROVAL", 0),
                        new DimensionCount("APPROVED", 1),
                        new DimensionCount("REJECTED", 0),
                        new DimensionCount("WITHDRAWN", 0));
    }

    @Test
    void endpointRejectsClientSuppliedDepartmentScopeAndUsesAuthenticatedActor() throws Exception {
        var service = mock(DepartmentStatisticsService.class);
        var controller = new DepartmentStatisticsController(service);
        var parameters = new LinkedMultiValueMap<String, String>();
        parameters.add("departmentId", "2");

        assertThatThrownBy(() -> controller.statistics(null, null, parameters))
                .isInstanceOf(DepartmentStatisticsException.class)
                .extracting(error -> ((DepartmentStatisticsException) error).reason())
                .isEqualTo(DepartmentStatisticsException.Reason.INVALID_QUERY);
        verifyNoInteractions(service);

        var principal = new AuthenticatedUser(31, "manager", "Manager", 1L,
                Set.of("EMPLOYEE", "DEPARTMENT_MANAGER"), "ACTIVE", 4);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
        controller.statistics(null, null, new LinkedMultiValueMap<>());
        verify(service).statistics(31, null, null);

        RequestMapping mapping = DepartmentStatisticsController.class.getAnnotation(RequestMapping.class);
        assertThat(mapping.value()).containsExactly("/api/statistics/department");
        assertThat(DepartmentStatisticsController.class.getDeclaredMethods())
                .anySatisfy(method -> assertThat(method.getAnnotation(GetMapping.class)).isNotNull());
    }
}
