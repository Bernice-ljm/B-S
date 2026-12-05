package edu.zju.approval.workflow.definition;

public record ApplicantDepartmentDutyRule(String dutyKey) implements ApproverRuleDefinition {
    public ApplicantDepartmentDutyRule {
        if (dutyKey == null || dutyKey.isBlank() || dutyKey.length() > 64
                || DirectUserRule.RESERVED_DUTY_KEY.equals(dutyKey)) {
            throw new IllegalArgumentException("applicant-department duty key is invalid");
        }
    }
}
