package edu.zju.approval.workflow.approver;

import edu.zju.approval.workflow.definition.ApproverRuleDefinition;
import edu.zju.approval.workflow.runtime.ApprovalMode;

import java.time.Instant;
import java.util.Objects;

public record ApproverResolutionRequest(
        ApproverRuleDefinition rule,
        ApprovalMode approvalMode,
        long applicantId,
        long applicantDepartmentId,
        Instant effectiveAt) {

    public ApproverResolutionRequest {
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(approvalMode, "approvalMode");
        if (applicantId <= 0 || applicantDepartmentId <= 0) {
            throw new IllegalArgumentException("applicant and department ids must be positive");
        }
        Objects.requireNonNull(effectiveAt, "effectiveAt");
    }
}
