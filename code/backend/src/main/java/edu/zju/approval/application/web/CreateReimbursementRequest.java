package edu.zju.approval.application.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CreateReimbursementRequest(
        @NotNull @Size(max = 200) String title,
        @Size(max = 2000) String remarks,
        @NotNull @Size(max = 5000) String explanation,
        @Positive Long sourceApplicationId,
        @Size(max = 1000) String overBudgetReason,
        @NotNull @Size(max = 100) List<@Valid Expense> expenseItems) {

    public record Expense(
            @NotNull ExpenseType expenseType,
            @NotNull LocalDate incurredAt,
            @NotNull BigDecimal amount,
            @NotNull @Size(max = 500) String purpose,
            boolean noReceiptException,
            @Size(max = 1000) String exceptionReason,
            @NotNull @Size(max = 20) List<@Valid Receipt> receipts) { }

    public record Receipt(@NotNull @Positive Long attachmentId,
                          @Size(max = 128) String receiptNo) { }
}
