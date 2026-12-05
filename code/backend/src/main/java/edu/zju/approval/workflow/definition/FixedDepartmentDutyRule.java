package edu.zju.approval.workflow.definition;

/** A department-duty rule whose scope is fixed by a stable organization code. */
public record FixedDepartmentDutyRule(String departmentCode, String dutyKey)
        implements ApproverRuleDefinition {

    public FixedDepartmentDutyRule {
        if (departmentCode == null || departmentCode.isBlank() || departmentCode.length() > 32
                || dutyKey == null || dutyKey.isBlank() || dutyKey.length() > 64
                || DirectUserRule.RESERVED_DUTY_KEY.equals(dutyKey)) {
            throw new IllegalArgumentException("fixed department-duty rule is invalid");
        }
    }
}
