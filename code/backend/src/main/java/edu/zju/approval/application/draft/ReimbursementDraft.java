package edu.zju.approval.application.draft;

import java.util.List;

public record ReimbursementDraft(ReimbursementDetails details,
                                 List<ExpenseItem> expenseItems,
                                 List<ReimbursementReceipt> receipts,
                                 List<AttachmentBinding> attachments) implements DraftContent {
    public ReimbursementDraft {
        expenseItems = List.copyOf(expenseItems);
        receipts = List.copyOf(receipts);
        attachments = List.copyOf(attachments);
    }
}
