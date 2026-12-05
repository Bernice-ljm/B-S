package edu.zju.approval.workflow.submission;

import edu.zju.approval.application.draft.ApplicationDraftAggregate;
import edu.zju.approval.application.draft.CustomApplicationDraft;
import edu.zju.approval.application.draft.ProcurementDraft;
import edu.zju.approval.application.draft.ReimbursementDraft;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.application.draft.TravelDraft;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;

@Component
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public final class SubmissionDraftValidator {
    public void validate(ApplicationDraftAggregate draft) {
        if (draft == null) throw invalid("DRAFT_REQUIRED", "draft is required");
        if (draft.application().title().isBlank()) {
            throw invalid("TITLE_REQUIRED", "application title is required");
        }
        switch (draft.content()) {
            case ProcurementDraft procurement -> validateProcurement(draft, procurement);
            case TravelDraft travel -> validateTravel(draft, travel);
            case ReimbursementDraft reimbursement -> validateReimbursement(draft, reimbursement);
            case CustomApplicationDraft custom -> validateCustom(custom);
        }
    }

    private static void validateProcurement(ApplicationDraftAggregate aggregate, ProcurementDraft draft) {
        if (draft.items().size() < 2) {
            throw invalid("PROCUREMENT_ITEMS_MIN_2", "procurement requires at least two items");
        }
        long itemTotal = 0;
        for (var item : draft.items()) {
            long computed;
            try {
                computed = item.quantity().multiply(BigDecimal.valueOf(item.unitPriceMinor()))
                        .setScale(0, RoundingMode.UNNECESSARY).longValueExact();
                itemTotal = Math.addExact(itemTotal, computed);
            } catch (ArithmeticException ex) {
                throw invalid("PROCUREMENT_AMOUNT_INVALID", "procurement item amount is not an exact minor-unit value");
            }
            if (computed != item.lineTotalMinor()) {
                throw invalid("PROCUREMENT_LINE_TOTAL_MISMATCH", "procurement line total must be recalculated");
            }
        }
        requireTotal(aggregate, itemTotal, "PROCUREMENT_TOTAL_MISMATCH");

        boolean singleSource = Boolean.TRUE.equals(draft.details().singleSource());
        if (draft.quotes().isEmpty()) {
            throw invalid("PROCUREMENT_QUOTE_REQUIRED", "procurement requires a chosen quote");
        }
        if (!singleSource && draft.quotes().size() < 2) {
            throw invalid("PROCUREMENT_QUOTES_MIN_2", "non-single-source procurement requires at least two quotes");
        }
        if (singleSource && (draft.details().singleSourceReason() == null
                || draft.details().singleSourceReason().isBlank())) {
            throw invalid("PROCUREMENT_SINGLE_SOURCE_REASON_REQUIRED", "single-source reason is required");
        }
        var selected = draft.quotes().stream().filter(quote -> quote.selected()).toList();
        if (selected.size() != 1 || draft.details().chosenQuoteId() == null
                || selected.getFirst().id() != draft.details().chosenQuoteId()) {
            throw invalid("PROCUREMENT_QUOTE_SELECTION_INVALID", "exactly one chosen quote is required");
        }
        long minimum = draft.quotes().stream().mapToLong(quote -> quote.quoteTotalMinor()).min().orElseThrow();
        if (selected.getFirst().quoteTotalMinor() > minimum
                && (selected.getFirst().selectionReason() == null
                || selected.getFirst().selectionReason().isBlank())) {
            throw invalid("PROCUREMENT_NON_LOWEST_REASON_REQUIRED", "non-lowest quote requires a reason");
        }
    }

    private static void validateTravel(ApplicationDraftAggregate aggregate, TravelDraft draft) {
        var details = draft.details();
        if (details.endAt().isBefore(details.startAt())) {
            throw invalid("TRAVEL_PERIOD_INVALID", "travel end must not precede start");
        }
        long expectedDays = ChronoUnit.DAYS.between(details.startAt().toLocalDate(),
                details.endAt().toLocalDate()) + 1;
        if (expectedDays != details.durationDays()) {
            throw invalid("TRAVEL_DURATION_MISMATCH", "travel duration must be recalculated by natural day");
        }
        requireTotal(aggregate, details.budgetMinor(), "TRAVEL_TOTAL_MISMATCH");
    }

    private static void validateReimbursement(ApplicationDraftAggregate aggregate, ReimbursementDraft draft) {
        if (draft.expenseItems().size() < 3) {
            throw invalid("REIMBURSEMENT_ITEMS_MIN_3", "reimbursement requires at least three expense items");
        }
        var receiptExpenseIds = new HashSet<Long>();
        draft.receipts().forEach(receipt -> receiptExpenseIds.add(receipt.expenseItemId()));
        long total = 0;
        try {
            for (var item : draft.expenseItems()) {
                total = Math.addExact(total, item.amountMinor());
                if (!item.noReceiptException() && !receiptExpenseIds.contains(item.id())) {
                    throw invalid("REIMBURSEMENT_RECEIPT_REQUIRED", "each receipted expense requires an attachment");
                }
                if (item.noReceiptException()
                        && (item.exceptionReason() == null || item.exceptionReason().isBlank())) {
                    throw invalid("REIMBURSEMENT_NO_RECEIPT_REASON_REQUIRED", "no-receipt reason is required");
                }
            }
        } catch (ArithmeticException ex) {
            throw invalid("REIMBURSEMENT_TOTAL_INVALID", "reimbursement total exceeds the supported range");
        }
        requireTotal(aggregate, total, "REIMBURSEMENT_TOTAL_MISMATCH");
    }

    private static void validateCustom(CustomApplicationDraft draft) {
        var values = new HashMap<Long, String>();
        draft.values().forEach(value -> values.put(value.templateFieldId(), value.valueText()));
        var attachmentFields = new HashSet<Long>();
        draft.fieldAttachments().forEach(value -> attachmentFields.add(value.templateFieldId()));
        for (var field : draft.fields()) {
            if (!field.required()) continue;
            boolean present = field.dataType() == TemplateFieldType.ATTACHMENT
                    ? attachmentFields.contains(field.id())
                    : values.containsKey(field.id()) && values.get(field.id()) != null
                    && !values.get(field.id()).isBlank();
            if (!present) {
                throw invalid("CUSTOM_REQUIRED_FIELD_MISSING",
                        "required custom field is missing: " + field.fieldKey());
            }
        }
    }

    private static void requireTotal(ApplicationDraftAggregate aggregate, long computed, String code) {
        if (aggregate.application().totalAmountMinor() == null
                || aggregate.application().totalAmountMinor() != computed) {
            throw invalid(code, "application total does not match server-recalculated business total");
        }
    }

    private static SubmissionValidationException invalid(String code, String message) {
        return new SubmissionValidationException(code, message);
    }
}
