package edu.zju.approval.application.web;

import edu.zju.approval.application.draft.ReimbursementBudgetPolicy;
import edu.zju.approval.application.warning.DuplicateReceiptCheckView;

import java.time.LocalDate;
import java.util.List;

public record ReimbursementView(String explanation, Long sourceApplicationId,
                                ReimbursementBudgetPolicy budgetPolicy,
                                String overBudgetReason, ReimbursementSourceOption source,
                                List<Expense> expenseItems,
                                DuplicateReceiptCheckView duplicateReceiptCheck) {
    public record Expense(long id, int sequenceNo, String expenseType, LocalDate incurredAt,
                         long amountMinor, String purpose, boolean noReceiptException,
                         String exceptionReason, List<Receipt> receipts) { }
    public record Receipt(long attachmentId, String receiptNo, String originalName,
                          String mimeType, long sizeBytes, String uploaderName) { }
}
