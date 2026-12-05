package edu.zju.approval.application.draft;

import java.time.LocalDate;

public record ExpenseItem(long id, long reimbursementId, String expenseType,
                          LocalDate incurredAt, long amountMinor, String purpose,
                          boolean noReceiptException, String exceptionReason,
                          int sequenceNo) {
}
