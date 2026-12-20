package edu.zju.approval.config;

import java.time.LocalDateTime;
import java.util.List;

final class AcceptanceDepartmentStatisticsFixture {
    static final String DISABLED_DEPARTMENT_CODE = "ACCEPTANCE_DISABLED_7C";

    static final List<Account> ACCOUNTS = List.of(
            new Account("pending.manager.7c", "待确认部门负责人（验收）",
                    "pending.manager.7c@example.test", "PENDING_CONFIRMATION", false),
            new Account("disabled.dept.manager.7c", "停用部门负责人（验收）",
                    "disabled.dept.manager.7c@example.test", "ACTIVE", true));

    static final List<Application> APPLICATIONS = List.of(
            new Application("ACC-7C-STAT-001", "PROCUREMENT", 2L, "IN_APPROVAL", 12_300L,
                    LocalDateTime.of(2026, 12, 1, 9, 0), "部门统计验收采购（审批中）"),
            new Application("ACC-7C-STAT-002", "TRAVEL", 2L, "APPROVED", 9_007_199_254_740_993L,
                    LocalDateTime.of(2026, 12, 2, 10, 0), "部门统计验收差旅（已通过）"),
            new Application("ACC-7C-STAT-003", "REIMBURSEMENT", 2L, "REJECTED", 8_800L,
                    LocalDateTime.of(2026, 12, 3, 23, 59, 59, 999_000_000),
                    "部门统计验收报销（已驳回）"),
            new Application("ACC-7C-STAT-004", "CUSTOM", 4L, "WITHDRAWN", null,
                    LocalDateTime.of(2026, 12, 4, 0, 0), "部门统计验收自定义（已撤回）"),
            new Application("ACC-7C-STAT-005", "PROCUREMENT", 2L, "APPROVED", 7L,
                    LocalDateTime.of(2026, 12, 4, 8, 0), "部门统计验收采购（已通过）"));

    private AcceptanceDepartmentStatisticsFixture() {
    }

    record Account(String username, String fullName, String email, String status,
                   boolean disabledDepartment) {
    }

    record Application(String applicationNo, String type, long applicantId, String status,
                       Long amountMinor, LocalDateTime submittedAt, String title) {
    }
}
