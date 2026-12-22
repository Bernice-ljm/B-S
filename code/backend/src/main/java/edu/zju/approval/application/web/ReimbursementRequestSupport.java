package edu.zju.approval.application.web;

import edu.zju.approval.application.draft.ReimbursementBudgetPolicy;
import edu.zju.approval.auth.AuthenticatedUser;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

final class ReimbursementRequestSupport {
    private ReimbursementRequestSupport() { }

    static Prepared prepare(AuthenticatedUser actor, CreateReimbursementRequest request,
                            ApplicationPortalMapper mapper) {
        if (request == null || actor == null) invalid("actor and reimbursement request are required");
        if (request.title() == null || request.explanation() == null || request.expenseItems() == null) {
            invalid("reimbursement title, explanation and expense list are required");
        }
        ReimbursementSourceOption source = null;
        if (request.sourceApplicationId() != null) {
            source = mapper.findEligibleReimbursementSource(actor.userId(), request.sourceApplicationId())
                    .orElseThrow(() -> new ApplicationPortalException(
                            ApplicationPortalException.Reason.INVALID_REQUEST,
                            "source must be an approved procurement or travel application owned by the applicant"));
        }
        if (request.overBudgetReason() != null && request.overBudgetReason().length() > 1000) {
            invalid("over-budget explanation is too long");
        }
        var seenAttachments = new HashSet<Long>();
        var expenses = new ArrayList<PreparedExpense>();
        LocalDate travelStart = null;
        LocalDate travelEnd = null;
        if (source != null && source.applicationType() == edu.zju.approval.application.domain.ApplicationType.TRAVEL) {
            var travel = mapper.findTravelDetail(source.id()).orElseThrow(() -> new ApplicationPortalException(
                    ApplicationPortalException.Reason.PERSISTENCE_CONFLICT,
                    "approved travel source is missing its travel detail"));
            travelStart = travel.startAt().toLocalDate();
            travelEnd = travel.endAt().toLocalDate();
        }
        long totalMinor = 0;
        for (int index = 0; index < request.expenseItems().size(); index++) {
            var expense = request.expenseItems().get(index);
            if (expense == null || expense.expenseType() == null || expense.incurredAt() == null
                    || expense.amount() == null || expense.purpose() == null) {
                invalid("each saved expense line requires a type, date, amount and purpose");
            }
            if (expense.incurredAt().isAfter(LocalDate.now())) invalid("expense date cannot be in the future");
            if (travelStart != null && (expense.incurredAt().isBefore(travelStart)
                    || expense.incurredAt().isAfter(travelEnd))) {
                invalid("expense date must fall within the linked travel period");
            }
            if (expense.purpose().isBlank()) invalid("expense purpose is required");
            if (expense.receipts() == null) invalid("expense receipt list is required");
            if (expense.noReceiptException()) {
                if (expense.exceptionReason() == null || expense.exceptionReason().isBlank()) {
                    invalid("no-receipt expenses require an explanation");
                }
                if (!expense.receipts().isEmpty()) invalid("an expense cannot be marked no-receipt and include receipts");
            } else if (expense.exceptionReason() != null && !expense.exceptionReason().isBlank()) {
                invalid("receipt exception text requires the no-receipt option");
            }
            long amountMinor;
            try {
                amountMinor = expense.amount().setScale(2, RoundingMode.UNNECESSARY)
                        .movePointRight(2).longValueExact();
                if (amountMinor <= 0) invalid("expense amount must be greater than zero");
                totalMinor = Math.addExact(totalMinor, amountMinor);
            } catch (ArithmeticException ex) {
                invalid("expense amount must be positive, exact to cents and within the supported range");
                return null;
            }
            var receipts = new ArrayList<PreparedReceipt>();
            for (var receipt : expense.receipts()) {
                if (receipt == null || receipt.attachmentId() == null || !seenAttachments.add(receipt.attachmentId())) {
                    invalid("a receipt attachment cannot be missing or reused within this reimbursement");
                }
                if (receipt.receiptNo() != null && receipt.receiptNo().isBlank()) {
                    invalid("receipt number must be omitted or contain non-whitespace text");
                }
                receipts.add(new PreparedReceipt(receipt.attachmentId(), trimToNull(receipt.receiptNo())));
            }
            String exceptionReason = expense.noReceiptException() ? expense.exceptionReason().trim() : null;
            ExpenseItemRow row = new ExpenseItemRow(expense.expenseType().name(), expense.incurredAt(),
                    amountMinor, expense.purpose().trim(), expense.noReceiptException(), exceptionReason,
                    index + 1);
            expenses.add(new PreparedExpense(row, List.copyOf(receipts)));
        }
        return new Prepared(trim(request.title()), trimToNull(request.remarks()),
                trim(request.explanation()), request.sourceApplicationId(),
                trimToNull(request.overBudgetReason()), ReimbursementBudgetPolicy.WARN_ONLY,
                totalMinor, List.copyOf(expenses), source);
    }

    private static String trim(String value) {
        return value.trim();
    }
    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
    private static void invalid(String message) {
        throw new ApplicationPortalException(ApplicationPortalException.Reason.INVALID_REQUEST, message);
    }

    record Prepared(String title, String remarks, String explanation, Long sourceApplicationId,
                    String overBudgetReason, ReimbursementBudgetPolicy budgetPolicy,
                    long totalAmountMinor, List<PreparedExpense> expenses,
                    ReimbursementSourceOption source) { }
    record PreparedExpense(ExpenseItemRow row, List<PreparedReceipt> receipts) { }
    record PreparedReceipt(long attachmentId, String receiptNo) { }
}
