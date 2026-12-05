package edu.zju.approval.workflow.submission;

import edu.zju.approval.application.domain.Application;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.application.draft.ApplicationDraftAggregate;
import edu.zju.approval.application.draft.ProcurementDetails;
import edu.zju.approval.application.draft.ProcurementDraft;
import edu.zju.approval.application.draft.ProcurementItem;
import edu.zju.approval.application.draft.ProcurementQuote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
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

    private static ApplicationDraftAggregate procurement(int itemCount, long applicationTotal) {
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
                        "best", null),
                new ProcurementQuote(12L, 10L, "two", 1100, LocalDate.of(2026, 12, 1), false,
                        null, null));
        return new ApplicationDraftAggregate(application,
                new ProcurementDraft(details, allItems.subList(0, itemCount), quotes, List.of()));
    }
}
