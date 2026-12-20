package edu.zju.approval.workflow.definition;

public sealed interface ApproverRuleDefinition
        permits ApplicantDepartmentDutyRule, DirectUserRule, DirectUsersRule, FixedDepartmentDutyRule {
}
