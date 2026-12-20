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
import java.util.Set;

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
        Set<Long> quotesWithScreenshots = new HashSet<>();
        draft.attachments().stream()
                .filter(binding -> binding.purpose()
                        == edu.zju.approval.application.draft.AttachmentPurpose.QUOTE)
                .filter(binding -> binding.quoteId() != null)
                .filter(binding -> Set.of("image/jpeg", "image/png").contains(binding.mimeType()))
                .forEach(binding -> quotesWithScreenshots.add(binding.quoteId()));
        for (var quote : draft.quotes()) {
            if (quote.purchaseUrl() == null || quote.purchaseUrl().isBlank()) {
                throw invalid("PROCUREMENT_QUOTE_EVIDENCE_REQUIRED",
                        "each online quote requires a purchase URL");
            }
            if (!quotesWithScreenshots.contains(quote.id())) {
                throw invalid("PROCUREMENT_QUOTE_SCREENSHOT_REQUIRED",
                        "each online quote requires a JPEG or PNG screenshot");
            }
        }
    }

    private static void validateTravel(ApplicationDraftAggregate aggregate, TravelDraft draft) {
        var details = draft.details();
        if (details.purpose() == null || details.purpose().isBlank()) {
            throw invalid("TRAVEL_PURPOSE_REQUIRED", "travel purpose is required");
        }
        if (details.origin() == null || details.origin().isBlank()) {
            throw invalid("TRAVEL_ORIGIN_REQUIRED", "travel origin is required");
        }
        if (details.destination() == null || details.destination().isBlank()) {
            throw invalid("TRAVEL_DESTINATION_REQUIRED", "travel destination is required");
        }
        if (details.endAt().isBefore(details.startAt())) {
            throw invalid("TRAVEL_PERIOD_INVALID", "travel end must not precede start");
        }
        long expectedDays = ChronoUnit.DAYS.between(details.startAt().toLocalDate(),
                details.endAt().toLocalDate()) + 1;
        if (expectedDays != details.durationDays()) {
            throw invalid("TRAVEL_DURATION_MISMATCH", "travel duration must be recalculated by natural day");
        }
        if (details.budgetMinor() < 0) {
            throw invalid("TRAVEL_BUDGET_INVALID", "travel budget must not be negative");
        }
        if (details.transportMode() == null) {
            throw invalid("TRAVEL_TRANSPORT_REQUIRED", "travel transport mode is required");
        }
        boolean notePresent = details.transportModeNote() != null && !details.transportModeNote().isBlank();
        if ((details.transportMode()
                == edu.zju.approval.application.draft.TransportMode.OTHER) != notePresent) {
            throw invalid("TRAVEL_TRANSPORT_NOTE_INVALID",
                    "only OTHER transport mode requires a transport note");
        }
        var sequences = new HashSet<Integer>();
        var systemUsers = new HashSet<Long>();
        for (var companion : draft.companions()) {
            if (companion.sequenceNo() <= 0 || !sequences.add(companion.sequenceNo())
                    || companion.companionName() == null || companion.companionName().isBlank()) {
                throw invalid("TRAVEL_COMPANION_INVALID", "travel companion data is invalid");
            }
            if (companion.companionType()
                    == edu.zju.approval.application.draft.TravelCompanionType.SYSTEM_USER) {
                if (companion.companionUserId() == null || !systemUsers.add(companion.companionUserId())) {
                    throw invalid("TRAVEL_COMPANION_INVALID", "system-user companions must be unique");
                }
            } else if (companion.companionUserId() != null) {
                throw invalid("TRAVEL_COMPANION_INVALID", "text companions cannot reference a user");
            }
        }
        requireTotal(aggregate, details.budgetMinor(), "TRAVEL_TOTAL_MISMATCH");
    }

    private static void validateReimbursement(ApplicationDraftAggregate aggregate, ReimbursementDraft draft) {
        if (draft.expenseItems().size() < 3) {
            throw invalid("REIMBURSEMENT_ITEMS_MIN_3", "reimbursement requires at least three expense items");
        }
        var receiptExpenseIds = new HashSet<Long>();
        var receiptIds = new HashSet<Long>();
        draft.receipts().forEach(receipt -> {
            if (receipt.expenseItemId() <= 0 || receipt.attachmentId() <= 0
                    || !receiptIds.add(receipt.attachmentId())) {
                throw invalid("REIMBURSEMENT_RECEIPT_INVALID", "receipt binding is invalid or duplicated");
            }
            receiptExpenseIds.add(receipt.expenseItemId());
        });
        var itemIds = new HashSet<Long>();
        var sequences = new HashSet<Integer>();
        long total = 0;
        try {
            for (var item : draft.expenseItems()) {
                if (item.id() <= 0 || !itemIds.add(item.id()) || item.sequenceNo() <= 0
                        || !sequences.add(item.sequenceNo())) {
                    throw invalid("REIMBURSEMENT_EXPENSE_INVALID", "expense lines must have unique IDs and order");
                }
                if (!Set.of("TRANSPORT", "ACCOMMODATION", "MEALS", "OFFICE", "OTHER")
                        .contains(item.expenseType())) {
                    throw invalid("REIMBURSEMENT_EXPENSE_TYPE_INVALID", "expense type is invalid");
                }
                if (item.incurredAt() == null || item.incurredAt().isAfter(java.time.LocalDate.now())
                        || item.purpose() == null || item.purpose().isBlank() || item.amountMinor() <= 0) {
                    throw invalid("REIMBURSEMENT_EXPENSE_INVALID", "expense date, purpose and positive amount are required");
                }
                total = Math.addExact(total, item.amountMinor());
                boolean hasReceipt = receiptExpenseIds.contains(item.id());
                boolean hasReason = item.exceptionReason() != null && !item.exceptionReason().isBlank();
                if (!item.noReceiptException() && (!hasReceipt || hasReason)) {
                    throw invalid("REIMBURSEMENT_RECEIPT_REQUIRED", "each receipted expense requires an attachment");
                }
                if (item.noReceiptException() && (!hasReason || hasReceipt)) {
                    throw invalid("REIMBURSEMENT_NO_RECEIPT_REASON_REQUIRED", "no-receipt reason is required");
                }
            }
        } catch (ArithmeticException ex) {
            throw invalid("REIMBURSEMENT_TOTAL_INVALID", "reimbursement total exceeds the supported range");
        }
        if (!itemIds.containsAll(receiptExpenseIds)) {
            throw invalid("REIMBURSEMENT_RECEIPT_INVALID", "receipt must reference an expense in this reimbursement");
        }
        requireTotal(aggregate, total, "REIMBURSEMENT_TOTAL_MISMATCH");
    }

    private static void validateCustom(CustomApplicationDraft draft) {
        var values = new HashMap<Long, String>();
        draft.values().forEach(value -> values.put(value.templateFieldId(), value.valueText()));
        var attachmentFields = new HashSet<Long>();
        draft.fieldAttachments().forEach(value -> attachmentFields.add(value.templateFieldId()));
        for (var field : draft.fields()) {
            String value = values.get(field.id());
            boolean present = field.dataType() == TemplateFieldType.ATTACHMENT
                    ? attachmentFields.contains(field.id())
                    : value != null && !value.isBlank();
            if (field.required() && !present) {
                throw invalid("CUSTOM_REQUIRED_FIELD_MISSING",
                        "required custom field is missing: " + field.fieldKey());
            }
            if (value != null && !value.isBlank()) {
                try {
                    edu.zju.approval.application.draft.TemplateFieldValidation.validateValue(field, value);
                } catch (IllegalArgumentException ex) {
                    throw invalid("CUSTOM_FIELD_VALUE_INVALID", ex.getMessage());
                }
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
