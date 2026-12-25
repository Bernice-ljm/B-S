package edu.zju.approval.workflow.submission;

import edu.zju.approval.application.domain.Application;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.application.draft.ApplicationDraftAggregate;
import edu.zju.approval.application.draft.AttachmentBinding;
import edu.zju.approval.application.draft.AttachmentPurpose;
import edu.zju.approval.application.draft.ProcurementDetails;
import edu.zju.approval.application.draft.ProcurementDraft;
import edu.zju.approval.application.draft.ProcurementItem;
import edu.zju.approval.application.draft.ProcurementQuote;
import edu.zju.approval.application.draft.TransportMode;
import edu.zju.approval.application.draft.TravelCompanion;
import edu.zju.approval.application.draft.TravelCompanionType;
import edu.zju.approval.application.draft.TravelDetails;
import edu.zju.approval.application.draft.TravelDraft;
import edu.zju.approval.application.draft.ReimbursementBudgetPolicy;
import edu.zju.approval.application.draft.ReimbursementDetails;
import edu.zju.approval.application.draft.ReimbursementDraft;
import edu.zju.approval.application.draft.ReimbursementReceipt;
import edu.zju.approval.application.draft.ExpenseItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubmissionDraftValidatorTests {
    private final SubmissionDraftValidator validator = new SubmissionDraftValidator();

    @Test
    void acceptsRecalculatedProcurementWithTwoItemsAndTwoQuotes() {
        assertThatCode(() -> validator.validate(procurement(2, 1000L)))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsTooFewItemsAndMismatchedServerTotalWithStableRuleCodes() {
        assertThatThrownBy(() -> validator.validate(procurement(1, 500L)))
                .isInstanceOf(SubmissionValidationException.class)
                .extracting(error -> ((SubmissionValidationException) error).ruleCode())
                .isEqualTo("PROCUREMENT_ITEMS_MIN_2");
        assertThatThrownBy(() -> validator.validate(procurement(2, 999L)))
                .isInstanceOf(SubmissionValidationException.class)
                .extracting(error -> ((SubmissionValidationException) error).ruleCode())
                .isEqualTo("PROCUREMENT_TOTAL_MISMATCH");
    }

    @Test
    void rejectsQuoteWithoutLinkOrBoundQuoteAttachment() {
        var draft = procurement(2, 1000L, false);

        assertThatThrownBy(() -> validator.validate(draft))
                .isInstanceOf(SubmissionValidationException.class)
                .extracting(error -> ((SubmissionValidationException) error).ruleCode())
                .isEqualTo("PROCUREMENT_QUOTE_EVIDENCE_REQUIRED");
    }

    @Test
    void rejectsScreenshotWithoutPurchaseUrl() {
        var draft = procurement(2, 1000L, false);
        var procurement = (ProcurementDraft) draft.content();
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 8, 0);
        var attachments = List.of(
                new AttachmentBinding(10L, 101L, AttachmentPurpose.QUOTE, 11L, now, 5L,
                        "quote-a.png", "image/png", 10L, "hash-a", now),
                new AttachmentBinding(10L, 102L, AttachmentPurpose.QUOTE, 12L, now, 5L,
                        "quote-b.png", "image/png", 10L, "hash-b", now));
        var withEvidence = new ApplicationDraftAggregate(draft.application(),
                new ProcurementDraft(procurement.details(), procurement.items(), procurement.quotes(), attachments));

        assertThatThrownBy(() -> validator.validate(withEvidence))
                .isInstanceOf(SubmissionValidationException.class)
                .extracting(error -> ((SubmissionValidationException) error).ruleCode())
                .isEqualTo("PROCUREMENT_QUOTE_EVIDENCE_REQUIRED");
    }

    @Test
    void rejectsSingleSourceWithoutReasonAndNonLowestSelectionWithoutReason() {
        var draft = procurement(2, 1000L);
        var procurement = (ProcurementDraft) draft.content();
        var singleSource = new ApplicationDraftAggregate(draft.application(), new ProcurementDraft(
                new ProcurementDetails(10L, "reason", LocalDate.of(2027, 1, 1),
                        1000, 11L, true, null), procurement.items(), procurement.quotes(),
                procurement.attachments()));
        assertThatThrownBy(() -> validator.validate(singleSource))
                .extracting(error -> ((SubmissionValidationException) error).ruleCode())
                .isEqualTo("PROCUREMENT_SINGLE_SOURCE_REASON_REQUIRED");

        var nonLowestQuotes = List.of(
                new ProcurementQuote(11L, 10L, "one", 1100, LocalDate.of(2026, 12, 1), true,
                        null, "https://example.test/a"),
                new ProcurementQuote(12L, 10L, "two", 1000, LocalDate.of(2026, 12, 1), false,
                        null, "https://example.test/b"));
        var nonLowest = new ApplicationDraftAggregate(draft.application(), new ProcurementDraft(
                procurement.details(), procurement.items(), nonLowestQuotes, List.of()));
        assertThatThrownBy(() -> validator.validate(nonLowest))
                .extracting(error -> ((SubmissionValidationException) error).ruleCode())
                .isEqualTo("PROCUREMENT_NON_LOWEST_REASON_REQUIRED");
    }

    @Test
    void rejectsFractionalMinorUnitsAndAmountOverflow() {
        var draft = procurement(2, 1000L);
        var procurement = (ProcurementDraft) draft.content();
        var fractional = List.of(
                new ProcurementItem(1L, 10L, "one", null, new BigDecimal("0.333"),
                        "piece", 100, 33, 1),
                procurement.items().get(1));
        var fractionalDraft = new ApplicationDraftAggregate(draft.application(), new ProcurementDraft(
                procurement.details(), fractional, procurement.quotes(), procurement.attachments()));
        assertThatThrownBy(() -> validator.validate(fractionalDraft))
                .extracting(error -> ((SubmissionValidationException) error).ruleCode())
                .isEqualTo("PROCUREMENT_AMOUNT_INVALID");

        var overflow = List.of(
                new ProcurementItem(1L, 10L, "one", null, BigDecimal.TWO,
                        "piece", Long.MAX_VALUE, Long.MAX_VALUE, 1),
                procurement.items().get(1));
        var overflowDraft = new ApplicationDraftAggregate(draft.application(), new ProcurementDraft(
                procurement.details(), overflow, procurement.quotes(), procurement.attachments()));
        assertThatThrownBy(() -> validator.validate(overflowDraft))
                .extracting(error -> ((SubmissionValidationException) error).ruleCode())
                .isEqualTo("PROCUREMENT_AMOUNT_INVALID");
    }

    @Test
    void acceptsCompleteTravelAndNaturalDayBoundary() {
        assertThatCode(() -> validator.validate(travel(
                LocalDateTime.of(2026, 12, 14, 23, 30),
                LocalDateTime.of(2026, 12, 15, 0, 15), 2, 12345L,
                TransportMode.RAIL, null, List.of(
                        new TravelCompanion(1, 10, 1, TravelCompanionType.TEXT, null, "Guest")))))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsIncompleteTravelPeriodDurationBudgetAndTransportAtSubmission() {
        assertTravelRule(travelWithPurpose(" "), "TRAVEL_PURPOSE_REQUIRED");
        assertTravelRule(travel(LocalDateTime.of(2026, 12, 15, 9, 0),
                LocalDateTime.of(2026, 12, 14, 9, 0), 1, 12345L,
                TransportMode.RAIL, null, List.of()), "TRAVEL_PERIOD_INVALID");
        assertTravelRule(travel(LocalDateTime.of(2026, 12, 14, 9, 0),
                LocalDateTime.of(2026, 12, 15, 9, 0), 1, 12345L,
                TransportMode.RAIL, null, List.of()), "TRAVEL_DURATION_MISMATCH");
        assertTravelRule(travel(LocalDateTime.of(2026, 12, 14, 9, 0),
                LocalDateTime.of(2026, 12, 14, 18, 0), 1, -1L,
                TransportMode.RAIL, null, List.of()), "TRAVEL_BUDGET_INVALID");
        assertTravelRule(travel(LocalDateTime.of(2026, 12, 14, 9, 0),
                LocalDateTime.of(2026, 12, 14, 18, 0), 1, 12345L,
                null, null, List.of()), "TRAVEL_TRANSPORT_REQUIRED");
        assertTravelRule(travel(LocalDateTime.of(2026, 12, 14, 9, 0),
                LocalDateTime.of(2026, 12, 14, 18, 0), 1, 12345L,
                TransportMode.OTHER, null, List.of()), "TRAVEL_TRANSPORT_NOTE_INVALID");
    }

    @Test
    void rejectsTravelTotalMismatchAndMalformedCompanions() {
        var valid = travel(LocalDateTime.of(2026, 12, 14, 9, 0),
                LocalDateTime.of(2026, 12, 14, 18, 0), 1, 12345L,
                TransportMode.CAR, null, List.of());
        var wrongTotalApplication = new Application(10L, "APP-10", ApplicationType.TRAVEL, 5L, 7L,
                "title", null, 1L, null, null, ApplicationStatus.DRAFT, null,
                valid.application().createdAt(), valid.application().updatedAt(), 0);
        assertTravelRule(new ApplicationDraftAggregate(wrongTotalApplication, valid.content()),
                "TRAVEL_TOTAL_MISMATCH");

        assertTravelRule(travel(LocalDateTime.of(2026, 12, 14, 9, 0),
                LocalDateTime.of(2026, 12, 14, 18, 0), 1, 12345L,
                TransportMode.CAR, null, List.of(
                        new TravelCompanion(1, 10, 1, TravelCompanionType.SYSTEM_USER, 8L, "A"),
                        new TravelCompanion(2, 10, 2, TravelCompanionType.SYSTEM_USER, 8L, "A"))),
                "TRAVEL_COMPANION_INVALID");
    }

    @Test
    void acceptsThreeReimbursementItemsWithReceiptsOrExplicitNoReceiptReason() {
        assertThatCode(() -> validator.validate(reimbursement(6000L,
                List.of(new ExpenseItem(101, 10, "TRANSPORT", LocalDate.now().minusDays(2),
                                1000, "Taxi", false, null, 1),
                        new ExpenseItem(102, 10, "MEALS", LocalDate.now().minusDays(1),
                                2000, "Client lunch", true, "Receipt unavailable", 2),
                        new ExpenseItem(103, 10, "OFFICE", LocalDate.now(),
                                3000, "Office supplies", false, null, 3)),
                List.of(new ReimbursementReceipt(101, 201, 10, "R-201", 5, "r.pdf",
                        "application/pdf", 100, "hash", LocalDateTime.now(), "Applicant"),
                        new ReimbursementReceipt(103, 203, 10, "R-203", 5, "r2.pdf",
                                "application/pdf", 100, "hash2", LocalDateTime.now(), "Applicant")))))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsTooFewExpensesMissingReceiptAndInvalidNoReceiptReason() {
        var two = List.of(
                new ExpenseItem(101, 10, "TRANSPORT", LocalDate.now(), 100, "Taxi", false, null, 1),
                new ExpenseItem(102, 10, "MEALS", LocalDate.now(), 200, "Meal", false, null, 2));
        assertReimbursementRule(reimbursement(300L, two, List.of()), "REIMBURSEMENT_ITEMS_MIN_3");

        var threeMissing = List.of(two.get(0), two.get(1),
                new ExpenseItem(103, 10, "OFFICE", LocalDate.now(), 300, "Paper", false, null, 3));
        assertReimbursementRule(reimbursement(600L, threeMissing, List.of()), "REIMBURSEMENT_RECEIPT_REQUIRED");

        var noReason = List.of(
                new ExpenseItem(101, 10, "TRANSPORT", LocalDate.now(), 100, "Taxi", true, null, 1),
                new ExpenseItem(102, 10, "MEALS", LocalDate.now(), 200, "Meal", true, "exception", 2),
                new ExpenseItem(103, 10, "OFFICE", LocalDate.now(), 300, "Paper", true, "exception", 3));
        assertReimbursementRule(reimbursement(600L, noReason, List.of()),
                "REIMBURSEMENT_NO_RECEIPT_REASON_REQUIRED");
    }

    @Test
    void acceptsDifferentExpenseCategoriesOnOneReimbursement() {
        var expenses = List.of(
                new ExpenseItem(101, 10, "PARKING_TOLLS", LocalDate.now(), 100, "Parking", true, "No ticket", 1),
                new ExpenseItem(102, 10, "SHIPPING", LocalDate.now(), 200, "Postage", true, "No receipt", 2),
                new ExpenseItem(103, 10, "OFFICE", LocalDate.now(), 300, "Paper", true, "No receipt", 3));
        assertThatCode(() -> validator.validate(reimbursement(600L, expenses, List.of())))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsAmountTypeDateSequenceReceiptAndCalculatedTotalMismatch() {
        var base = List.of(
                new ExpenseItem(101, 10, "TRANSPORT", LocalDate.now(), 100, "Taxi", false, null, 1),
                new ExpenseItem(102, 10, "MEALS", LocalDate.now(), 200, "Meal", false, null, 2),
                new ExpenseItem(103, 10, "OFFICE", LocalDate.now(), 300, "Paper", false, null, 3));
        var receipts = List.of(
                new ReimbursementReceipt(101, 201, 10, null, 5, "a.pdf", "application/pdf", 10,
                        "hash1", LocalDateTime.now(), "Applicant"),
                new ReimbursementReceipt(102, 202, 10, null, 5, "b.pdf", "application/pdf", 10,
                        "hash2", LocalDateTime.now(), "Applicant"),
                new ReimbursementReceipt(103, 203, 10, null, 5, "c.pdf", "application/pdf", 10,
                        "hash3", LocalDateTime.now(), "Applicant"));
        assertReimbursementRule(reimbursement(601, base, receipts), "REIMBURSEMENT_TOTAL_MISMATCH");

        var invalidType = new ArrayList<>(base);
        invalidType.set(0, new ExpenseItem(101, 10, "INVALID", LocalDate.now(), 100, "Taxi", false, null, 1));
        assertReimbursementRule(reimbursement(600, invalidType, receipts), "REIMBURSEMENT_EXPENSE_TYPE_INVALID");

        var nonPositive = new ArrayList<>(base);
        nonPositive.set(0, new ExpenseItem(101, 10, "TRANSPORT", LocalDate.now(), 0, "Taxi", false, null, 1));
        assertReimbursementRule(reimbursement(500, nonPositive, receipts), "REIMBURSEMENT_EXPENSE_INVALID");

        var future = new ArrayList<>(base);
        future.set(0, new ExpenseItem(101, 10, "TRANSPORT", LocalDate.now().plusDays(1), 100, "Taxi", false, null, 1));
        assertReimbursementRule(reimbursement(600, future, receipts), "REIMBURSEMENT_EXPENSE_INVALID");
    }

    private void assertReimbursementRule(ApplicationDraftAggregate draft, String rule) {
        assertThatThrownBy(() -> validator.validate(draft))
                .isInstanceOf(SubmissionValidationException.class)
                .extracting(error -> ((SubmissionValidationException) error).ruleCode())
                .isEqualTo(rule);
    }

    private static ApplicationDraftAggregate reimbursement(long total, List<ExpenseItem> items,
            List<ReimbursementReceipt> receipts) {
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 8, 0);
        var application = new Application(10L, "APP-10", ApplicationType.REIMBURSEMENT, 5L, 7L,
                "title", null, total, null, null, ApplicationStatus.DRAFT, null, now, now, 0);
        var details = new ReimbursementDetails(10, null, "reimbursement explanation",
                ReimbursementBudgetPolicy.WARN_ONLY, null);
        return new ApplicationDraftAggregate(application,
                new ReimbursementDraft(details, items, receipts, List.of()));
    }

    private void assertTravelRule(ApplicationDraftAggregate draft, String rule) {
        assertThatThrownBy(() -> validator.validate(draft))
                .isInstanceOf(SubmissionValidationException.class)
                .extracting(error -> ((SubmissionValidationException) error).ruleCode())
                .isEqualTo(rule);
    }

    private static ApplicationDraftAggregate travelWithPurpose(String purpose) {
        var draft = travel(LocalDateTime.of(2026, 12, 14, 9, 0),
                LocalDateTime.of(2026, 12, 14, 18, 0), 1, 12345L,
                TransportMode.RAIL, null, List.of());
        var content = (TravelDraft) draft.content();
        var detail = content.details();
        return new ApplicationDraftAggregate(draft.application(), new TravelDraft(
                new TravelDetails(detail.applicationId(), purpose, detail.origin(), detail.destination(),
                        detail.startAt(), detail.endAt(), detail.budgetMinor(), detail.durationDays(),
                        detail.transportMode(), detail.transportModeNote()), content.companions(), content.attachments()));
    }

    private static ApplicationDraftAggregate travel(LocalDateTime start, LocalDateTime end,
                                                      int durationDays, long budgetMinor,
                                                      TransportMode mode, String modeNote,
                                                      List<TravelCompanion> companions) {
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 8, 0);
        var application = new Application(10L, "APP-10", ApplicationType.TRAVEL, 5L, 7L,
                "title", null, Math.max(0, budgetMinor), null, null,
                ApplicationStatus.DRAFT, null, now, now, 0);
        var details = new TravelDetails(10L, "Customer visit", "Hangzhou", "Shanghai",
                start, end, budgetMinor, durationDays, mode, modeNote);
        return new ApplicationDraftAggregate(application, new TravelDraft(details, companions, List.of()));
    }

    private static ApplicationDraftAggregate procurement(int itemCount, long applicationTotal) {
        return procurement(itemCount, applicationTotal, true);
    }

    private static ApplicationDraftAggregate procurement(int itemCount, long applicationTotal,
                                                           boolean includeUrls) {
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 8, 0);
        var application = new Application(10L, "APP-10", ApplicationType.PROCUREMENT, 5L, 7L,
                "title", null, applicationTotal, null, null, ApplicationStatus.DRAFT, null, now, now, 0);
        var allItems = List.of(
                new ProcurementItem(1L, 10L, "one", null, BigDecimal.ONE, "piece", 500, 500, 1),
                new ProcurementItem(2L, 10L, "two", null, BigDecimal.ONE, "piece", 500, 500, 2));
        var details = new ProcurementDetails(10L, "reason", LocalDate.of(2027, 1, 1),
                1000, 11L, false, null);
        var quotes = List.of(
                new ProcurementQuote(11L, 10L, "one", 1000, LocalDate.of(2026, 12, 1), true,
                        "best", includeUrls ? "https://example.test/a" : null),
                new ProcurementQuote(12L, 10L, "two", 1100, LocalDate.of(2026, 12, 1), false,
                        null, includeUrls ? "https://example.test/b" : null));
        var screenshots = includeUrls ? List.of(
                new AttachmentBinding(10L, 101L, AttachmentPurpose.QUOTE, 11L, now, 5L,
                        "quote-a.png", "image/png", 10L, "hash-a", now),
                new AttachmentBinding(10L, 102L, AttachmentPurpose.QUOTE, 12L, now, 5L,
                        "quote-b.jpg", "image/jpeg", 10L, "hash-b", now)) : List.<AttachmentBinding>of();
        return new ApplicationDraftAggregate(application,
                new ProcurementDraft(details, allItems.subList(0, itemCount), quotes, screenshots));
    }
}
