package edu.zju.approval.application.web;

import java.time.LocalDate;

public final class ExpenseItemRow {
    private Long id;
    private final String expenseType;
    private final LocalDate incurredAt;
    private final long amountMinor;
    private final String purpose;
    private final boolean noReceiptException;
    private final String exceptionReason;
    private final int sequenceNo;

    public ExpenseItemRow(String expenseType, LocalDate incurredAt, long amountMinor, String purpose,
                          boolean noReceiptException, String exceptionReason, int sequenceNo) {
        this.expenseType = expenseType;
        this.incurredAt = incurredAt;
        this.amountMinor = amountMinor;
        this.purpose = purpose;
        this.noReceiptException = noReceiptException;
        this.exceptionReason = exceptionReason;
        this.sequenceNo = sequenceNo;
    }
    public Long getId() { return id; }
    public String getExpenseType() { return expenseType; }
    public LocalDate getIncurredAt() { return incurredAt; }
    public long getAmountMinor() { return amountMinor; }
    public String getPurpose() { return purpose; }
    public boolean isNoReceiptException() { return noReceiptException; }
    public String getExceptionReason() { return exceptionReason; }
    public int getSequenceNo() { return sequenceNo; }
}
