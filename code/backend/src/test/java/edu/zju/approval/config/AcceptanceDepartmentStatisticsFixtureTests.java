package edu.zju.approval.config;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class AcceptanceDepartmentStatisticsFixtureTests {
    @Test
    void applicationFixtureMatchesDepartmentStatisticsAcceptanceContract() {
        var applications = AcceptanceDepartmentStatisticsFixture.APPLICATIONS;

        assertThat(applications).hasSize(5);
        assertThat(countBy(applications.stream().map(
                AcceptanceDepartmentStatisticsFixture.Application::status).toList()))
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        "IN_APPROVAL", 1L, "APPROVED", 2L, "REJECTED", 1L, "WITHDRAWN", 1L));
        assertThat(countBy(applications.stream().map(
                AcceptanceDepartmentStatisticsFixture.Application::type).toList()))
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        "PROCUREMENT", 2L, "TRAVEL", 1L, "REIMBURSEMENT", 1L, "CUSTOM", 1L));

        assertThat(approvedAmount(applications)).isEqualTo(new BigInteger("9007199254741000"));
        var bounded = applications.stream()
                .filter(item -> !item.submittedAt().toLocalDate().isBefore(LocalDate.of(2026, 12, 1)))
                .filter(item -> !item.submittedAt().toLocalDate().isAfter(LocalDate.of(2026, 12, 3)))
                .toList();
        assertThat(bounded).hasSize(3);
        assertThat(approvedAmount(bounded)).isEqualTo(new BigInteger("9007199254740993"));
        assertThat(applications).extracting(
                AcceptanceDepartmentStatisticsFixture.Application::applicationNo)
                .doesNotHaveDuplicates();
    }

    @Test
    void accountFixtureRepresentsPendingAndDisabledDepartmentBoundaries() {
        assertThat(AcceptanceDepartmentStatisticsFixture.ACCOUNTS)
                .extracting(AcceptanceDepartmentStatisticsFixture.Account::username,
                        AcceptanceDepartmentStatisticsFixture.Account::status,
                        AcceptanceDepartmentStatisticsFixture.Account::disabledDepartment)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(
                                "pending.manager.7c", "PENDING_CONFIRMATION", false),
                        org.assertj.core.groups.Tuple.tuple(
                                "disabled.dept.manager.7c", "ACTIVE", true));
    }

    private static Map<String, Long> countBy(List<String> values) {
        return values.stream()
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }

    private static BigInteger approvedAmount(
            Iterable<AcceptanceDepartmentStatisticsFixture.Application> applications) {
        BigInteger total = BigInteger.ZERO;
        for (var application : applications) {
            if ("APPROVED".equals(application.status()) && application.amountMinor() != null) {
                total = total.add(BigInteger.valueOf(application.amountMinor()));
            }
        }
        return total;
    }
}
