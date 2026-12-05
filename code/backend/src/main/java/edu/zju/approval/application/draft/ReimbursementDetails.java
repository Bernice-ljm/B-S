package edu.zju.approval.application.draft;

public record ReimbursementDetails(long applicationId, Long sourceApplicationId,
                                   String explanation,
                                   ReimbursementBudgetPolicy budgetPolicySnapshot,
                                   String overBudgetReason) {
}
