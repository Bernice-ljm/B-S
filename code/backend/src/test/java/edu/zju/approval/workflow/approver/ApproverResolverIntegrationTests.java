package edu.zju.approval.workflow.approver;

import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.definition.DirectUserRule;
import edu.zju.approval.workflow.definition.FixedDepartmentDutyRule;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.context.transaction.TransactionalTestExecutionListener;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static edu.zju.approval.workflow.approver.ApproverResolutionResult.FailureReason;
import static edu.zju.approval.workflow.approver.ApproverResolutionResult.SourceType;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
@TestExecutionListeners(
        listeners = {DependencyInjectionTestExecutionListener.class,
                TransactionalTestExecutionListener.class},
        mergeMode = TestExecutionListeners.MergeMode.REPLACE_DEFAULTS)
@Transactional
class ApproverResolverIntegrationTests {
    private static final Instant EFFECTIVE_AT = Instant.parse("2026-07-01T01:30:00Z");

    @Autowired
    private ApproverResolver resolver;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> requiredEnvironment("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username",
                () -> requiredEnvironment("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password",
                () -> requiredEnvironment("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
        registry.add("app.persistence.enabled", () -> true);
    }

    @Test
    void resolvesApplicantDepartmentPrimaryThroughTheRealMapper() {
        var result = success(resolver.resolve(request(
                new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"), 2, 1)));

        assertThat(result.approvers()).containsExactly(
                new ApproverResolutionResult.ResolvedApprover(
                        3, SourceType.POSITION_ASSIGNMENT, 1L, 1));
    }

    @Test
    void resolvesFinanceByStableCodeInsteadOfApplicantDepartment() {
        var result = success(resolver.resolve(request(
                new FixedDepartmentDutyRule("FINANCE", "FINANCE_APPROVER"), 2, 1)));

        assertThat(result.approvers()).containsExactly(
                new ApproverResolutionResult.ResolvedApprover(
                        6, SourceType.POSITION_ASSIGNMENT, 3L, 1));
    }

    @Test
    void reportsUnknownFixedDepartmentAndUnknownDirectUserWithDistinctReasons() {
        var missingScope = failure(resolver.resolve(request(
                new FixedDepartmentDutyRule("MISSING", "FINANCE_APPROVER"), 2, 1)));
        assertThat(missingScope.reason()).isEqualTo(FailureReason.SCOPE_NOT_CONFIGURED);

        var missingUser = failure(resolver.resolve(request(new DirectUserRule(999_999), 2, 1)));
        assertThat(missingUser.reason()).isEqualTo(FailureReason.USER_NOT_FOUND);
    }

    @Test
    void enforcesLeftClosedRightOpenAssignmentsInTheFinalResolution() {
        var beforeStart = failure(resolver.resolve(requestAt(
                new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"), 2, 1,
                Instant.parse("2025-12-31T15:59:59.999Z"))));
        assertThat(beforeStart.reason()).isEqualTo(FailureReason.NO_CANDIDATES);

        var atStart = success(resolver.resolve(requestAt(
                new ApplicantDepartmentDutyRule("DEPARTMENT_MANAGER"), 2, 1,
                Instant.parse("2025-12-31T16:00:00Z"))));
        assertThat(atStart.approvers()).extracting(
                ApproverResolutionResult.ResolvedApprover::userId).containsExactly(3L);
    }

    private static ApproverResolutionRequest request(
            edu.zju.approval.workflow.definition.ApproverRuleDefinition rule,
            long applicantId,
            long applicantDepartmentId) {
        return requestAt(rule, applicantId, applicantDepartmentId, EFFECTIVE_AT);
    }

    private static ApproverResolutionRequest requestAt(
            edu.zju.approval.workflow.definition.ApproverRuleDefinition rule,
            long applicantId,
            long applicantDepartmentId,
            Instant effectiveAt) {
        return new ApproverResolutionRequest(rule, ApprovalMode.SINGLE, applicantId,
                applicantDepartmentId, effectiveAt);
    }

    private static ApproverResolutionResult.Success success(ApproverResolutionResult result) {
        assertThat(result).isInstanceOf(ApproverResolutionResult.Success.class);
        return (ApproverResolutionResult.Success) result;
    }

    private static ApproverResolutionResult.Failure failure(ApproverResolutionResult result) {
        assertThat(result).isInstanceOf(ApproverResolutionResult.Failure.class);
        return (ApproverResolutionResult.Failure) result;
    }

    private static String requiredEnvironment(String name) {
        var value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required for MySQL integration tests");
        }
        return value;
    }
}
