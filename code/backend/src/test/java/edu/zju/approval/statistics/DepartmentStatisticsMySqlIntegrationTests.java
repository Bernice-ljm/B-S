package edu.zju.approval.statistics;

import edu.zju.approval.admin.AdminUserCommandService;
import edu.zju.approval.admin.IdentityReviewCommandService;
import edu.zju.approval.auth.RegistrationRequest;
import edu.zju.approval.user.UserIdentityService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE7B_TEST_DB_URL", matches = ".+")
class DepartmentStatisticsMySqlIntegrationTests {
    private static final String USER_PREFIX = "deptstats.it.";
    private static final String APPLICATION_PREFIX = "DS7B-";
    private static final String DEPARTMENT_CODE = "DS7B_CHILD";

    @Autowired DepartmentStatisticsService statistics;
    @Autowired AdminUserCommandService userCommands;
    @Autowired IdentityReviewCommandService reviewCommands;
    @Autowired UserIdentityService identities;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("STAGE7B_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> required("STAGE7B_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("STAGE7B_TEST_DB_PASSWORD"));
        registry.add("app.storage.attachment-root", () -> required("STAGE7B_TEST_ATTACHMENT_ROOT"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.flyway.target", () -> "8");
        registry.add("app.persistence.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM applications WHERE application_no LIKE ?", APPLICATION_PREFIX + "%");
        jdbc.update("DELETE FROM admin_audit_logs WHERE reason LIKE 'deptstats-it-%'");
        jdbc.update("DELETE i FROM idempotency_records i JOIN users u ON u.id=i.resource_id "
                + "WHERE u.username LIKE ? AND i.operation IN ('ROLE_GRANT','ROLE_REVOKE')", USER_PREFIX + "%");
        jdbc.update("DELETE i FROM idempotency_records i JOIN membership_requests mr ON mr.id=i.resource_id "
                + "JOIN users u ON u.id=mr.user_id WHERE u.username LIKE ? "
                + "AND i.operation IN ('IDENTITY_APPROVE','IDENTITY_REJECT')", USER_PREFIX + "%");
        jdbc.update("DELETE ur FROM user_roles ur JOIN users u ON u.id=ur.user_id WHERE u.username LIKE ?",
                USER_PREFIX + "%");
        jdbc.update("DELETE mr FROM membership_requests mr JOIN users u ON u.id=mr.user_id WHERE u.username LIKE ?",
                USER_PREFIX + "%");
        jdbc.update("DELETE FROM users WHERE username LIKE ?", USER_PREFIX + "%");
        jdbc.update("DELETE FROM departments WHERE department_code=?", DEPARTMENT_CODE);
    }

    @Test
    void explicitRoleGrantEnablesOnlyFormalDepartmentAndRevocationImmediatelyRemovesAccess() {
        long userId = activeEmployee("lifecycle");
        long initialVersion = authorizationVersion(userId);

        assertThatThrownBy(() -> statistics.statistics(userId, null, null))
                .isInstanceOf(DepartmentStatisticsException.class)
                .extracting(error -> ((DepartmentStatisticsException) error).reason())
                .isEqualTo(DepartmentStatisticsException.Reason.ACCESS_DENIED);

        String grantKey = UUID.randomUUID().toString();
        userCommands.changeRole(1, userId, "DEPARTMENT_MANAGER", "deptstats-it-grant", grantKey, true);
        userCommands.changeRole(1, userId, "DEPARTMENT_MANAGER", "deptstats-it-grant", grantKey, true);
        assertThat(statistics.statistics(userId, null, null).scope().departmentId()).isEqualTo(1);
        assertThat(authorizationVersion(userId)).isEqualTo(initialVersion + 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs "
                + "WHERE target_id=? AND action='ROLE_GRANTED' AND reason='deptstats-it-grant'",
                Integer.class, userId)).isEqualTo(1);

        userCommands.changeRole(1, userId, "DEPARTMENT_MANAGER", "deptstats-it-revoke",
                UUID.randomUUID().toString(), false);
        assertThat(authorizationVersion(userId)).isEqualTo(initialVersion + 2);
        assertThatThrownBy(() -> statistics.statistics(userId, null, null))
                .isInstanceOf(DepartmentStatisticsException.class)
                .extracting(error -> ((DepartmentStatisticsException) error).reason())
                .isEqualTo(DepartmentStatisticsException.Reason.ACCESS_DENIED);
    }

    @Test
    void aggregatesSubmittedApplicationSnapshotDepartmentWithExactMinorUnitsAndBoundaries() {
        long manager = activeEmployee("aggregate");
        userCommands.changeRole(1, manager, "DEPARTMENT_MANAGER", "deptstats-it-aggregate",
                UUID.randomUUID().toString(), true);

        long childDepartment = insertChildDepartment();
        insertApplication("P-START", "PROCUREMENT", 4, 1, "APPROVED", 9007199254740991L,
                "2026-03-01 00:00:00.000");
        insertApplication("T-MIDDLE", "TRAVEL", 4, 1, "IN_APPROVAL", 2000L,
                "2026-03-15 12:00:00.000");
        insertApplication("R-END", "REIMBURSEMENT", 4, 1, "APPROVED", 19L,
                "2026-03-31 23:59:59.999");
        insertApplication("P-REJECT", "PROCUREMENT", 4, 1, "REJECTED", 700L,
                "2026-03-20 08:00:00.000");
        insertApplication("P-WITHDRAW", "PROCUREMENT", 4, 1, "WITHDRAWN", 800L,
                "2026-03-21 08:00:00.000");
        insertDraft("DRAFT", 4, 1);
        insertApplication("OTHER-DEPARTMENT", "PROCUREMENT", 4, 2, "APPROVED", 5000L,
                "2026-03-10 08:00:00.000");
        insertApplication("CHILD-DEPARTMENT", "PROCUREMENT", 4, childDepartment, "APPROVED", 6000L,
                "2026-03-10 08:00:00.000");
        insertApplication("NEXT-DAY", "PROCUREMENT", 4, 1, "APPROVED", 100L,
                "2026-04-01 00:00:00.000");

        var result = statistics.statistics(manager, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));

        assertThat(result.scope().departmentId()).isEqualTo(1);
        assertThat(result.scope().draftsIncluded()).isFalse();
        assertThat(result.scope().childDepartmentsIncluded()).isFalse();
        assertThat(result.applications().total()).isEqualTo(5);
        assertThat(result.applications().inApproval()).isEqualTo(1);
        assertThat(result.applications().approved()).isEqualTo(2);
        assertThat(result.applications().rejected()).isEqualTo(1);
        assertThat(result.applications().withdrawn()).isEqualTo(1);
        assertThat(result.approvedAmountMinor()).isEqualTo("9007199254741010");
        assertThat(result.applicationTypes()).extracting("key", "count").containsExactly(
                org.assertj.core.groups.Tuple.tuple("PROCUREMENT", 3L),
                org.assertj.core.groups.Tuple.tuple("TRAVEL", 1L),
                org.assertj.core.groups.Tuple.tuple("REIMBURSEMENT", 1L),
                org.assertj.core.groups.Tuple.tuple("CUSTOM", 0L));
        assertThat(result.applicationStatuses()).extracting("key", "count").containsExactly(
                org.assertj.core.groups.Tuple.tuple("IN_APPROVAL", 1L),
                org.assertj.core.groups.Tuple.tuple("APPROVED", 2L),
                org.assertj.core.groups.Tuple.tuple("REJECTED", 1L),
                org.assertj.core.groups.Tuple.tuple("WITHDRAWN", 1L));
        assertThat(result.monthlyTrend()).singleElement().satisfies(month -> {
            assertThat(month.month()).isEqualTo("2026-03");
            assertThat(month.total()).isEqualTo(5);
        });
    }

    private long activeEmployee(String suffix) {
        String username = USER_PREFIX + suffix;
        long userId = identities.register(new RegistrationRequest(username, "Department Stats IT",
                username + "@example.test", "Password-123", 1L));
        long requestId = jdbc.queryForObject("SELECT id FROM membership_requests WHERE user_id=? AND status='PENDING'",
                Long.class, userId);
        reviewCommands.approve(1, requestId, "deptstats-it-approve", UUID.randomUUID().toString());
        return userId;
    }

    private long insertChildDepartment() {
        jdbc.update("INSERT INTO departments(department_code,name,parent_id,status) VALUES(?, 'DS7B Child', 1, 'ACTIVE')",
                DEPARTMENT_CODE);
        return jdbc.queryForObject("SELECT id FROM departments WHERE department_code=?", Long.class, DEPARTMENT_CODE);
    }

    private void insertApplication(String suffix, String type, long applicantId, long departmentId,
                                   String status, long amount, String submittedAt) {
        jdbc.update("INSERT INTO applications(application_no,application_type,applicant_id,department_id,title,status,"
                        + "total_amount_minor,submitted_at) VALUES(?,?,?,?,?,?,?,?)",
                APPLICATION_PREFIX + suffix, type, applicantId, departmentId, suffix, status, amount,
                java.sql.Timestamp.valueOf(submittedAt));
    }

    private void insertDraft(String suffix, long applicantId, long departmentId) {
        jdbc.update("INSERT INTO applications(application_no,application_type,applicant_id,department_id,title,status) "
                        + "VALUES(?, 'PROCUREMENT', ?, ?, ?, 'DRAFT')",
                APPLICATION_PREFIX + suffix, applicantId, departmentId, suffix);
    }

    private long authorizationVersion(long userId) {
        return jdbc.queryForObject("SELECT authorization_version FROM users WHERE id=?", Long.class, userId);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}

