package edu.zju.approval.application.web;

import edu.zju.approval.application.draft.ReimbursementBudgetPolicy;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.attachment.AttachmentService;
import edu.zju.approval.auth.AuthenticatedUser;
import edu.zju.approval.workflow.submission.WorkflowSubmissionService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReimbursementApplicationServiceTests {
    private final ApplicationPortalMapper mapper = mock(ApplicationPortalMapper.class);
    private final AttachmentService attachments = mock(AttachmentService.class);
    private final ApplicationPortalService service = new ApplicationPortalService(
            mapper, mock(WorkflowSubmissionService.class), attachments);
    private final AuthenticatedUser applicant = new AuthenticatedUser(
            7, "applicant", "Applicant", 3L, Set.of("EMPLOYEE"), "ACTIVE");

    @Test
    void createsDraftWithServerRecalculatedTotalAndExpenseBoundReceipts() throws Exception {
        when(mapper.findEligibleReimbursementSource(7, 501)).thenReturn(Optional.of(source(501)));
        when(mapper.insertApplication(any())).thenAnswer(invocation -> {
            ApplicationCreateRow row = invocation.getArgument(0);
            var id = ApplicationCreateRow.class.getDeclaredField("id");
            id.setAccessible(true); id.set(row, 61L); return 1;
        });
        when(mapper.insertReimbursementDetails(61, 501L, "Meals and transit",
                ReimbursementBudgetPolicy.WARN_ONLY, null)).thenReturn(1);
        when(mapper.insertExpenseItem(eq(61L), any())).thenAnswer(new org.mockito.stubbing.Answer<Integer>() {
            private long nextId = 701;
            @Override public Integer answer(org.mockito.invocation.InvocationOnMock invocation) throws Throwable {
                ExpenseItemRow row = invocation.getArgument(1);
                var id = ExpenseItemRow.class.getDeclaredField("id");
                id.setAccessible(true); id.set(row, nextId++); return 1;
            }
        });

        CreatedApplication result = service.createReimbursement(applicant, request());

        assertThat(result.id()).isEqualTo(61);
        assertThat(result.applicationType()).isEqualTo(ApplicationType.REIMBURSEMENT);
        assertThat(result.totalAmountMinor()).isEqualTo(4000L);
        ArgumentCaptor<ApplicationCreateRow> app = ArgumentCaptor.forClass(ApplicationCreateRow.class);
        verify(mapper).insertApplication(app.capture());
        assertThat(app.getValue().getSourceApplicationId()).isEqualTo(501L);
        assertThat(app.getValue().getCopiedFromApplicationId()).isNull();
        ArgumentCaptor<ExpenseItemRow> expenses = ArgumentCaptor.forClass(ExpenseItemRow.class);
        verify(mapper, times(2)).insertExpenseItem(eq(61L), expenses.capture());
        assertThat(expenses.getAllValues()).extracting(ExpenseItemRow::getAmountMinor).containsExactly(1250L, 2750L);
        assertThat(expenses.getAllValues().getFirst().isNoReceiptException()).isFalse();
        assertThat(expenses.getAllValues().getLast().getExceptionReason()).isEqualTo("Vendor could not issue a receipt");
        verify(attachments).bindReceipt(eq(applicant), eq(61L), any());
    }

    @Test
    void permitsAnIndependentDraftWithoutSourceOrExpenses() {
        when(mapper.insertApplication(any())).thenAnswer(invocation -> {
            ApplicationCreateRow row = invocation.getArgument(0);
            try { var id = ApplicationCreateRow.class.getDeclaredField("id"); id.setAccessible(true); id.set(row, 62L); }
            catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
            return 1;
        });
        when(mapper.insertReimbursementDetails(62, null, "Independent reimbursement",
                ReimbursementBudgetPolicy.WARN_ONLY, null)).thenReturn(1);

        CreatedApplication result = service.createReimbursement(applicant,
                new CreateReimbursementRequest("title", null, "Independent reimbursement", null,
                        null, List.of()));

        assertThat(result.totalAmountMinor()).isZero();
        verify(attachments, never()).bindReceipt(any(), any(Long.class), any());
    }

    @Test
    void rejectsUnownedUnapprovedOrUnsupportedSources() {
        when(mapper.findEligibleReimbursementSource(7, 501)).thenReturn(Optional.empty());

        assertInvalid(request());

        verify(mapper, never()).insertApplication(any());
    }

    @Test
    void rejectsFractionalCentDuplicateReceiptAndInvalidNoReceiptState() {
        var fractional = new CreateReimbursementRequest("title", null, "explanation", null, null,
                List.of(expense("1.001", false, null, List.of())));
        assertInvalid(fractional);

        var duplicateReceipt = new CreateReimbursementRequest("title", null, "explanation", null, null,
                List.of(expense("1.00", false, null, List.of(new CreateReimbursementRequest.Receipt(90L, null))),
                        expense("2.00", false, null, List.of(new CreateReimbursementRequest.Receipt(90L, null)))));
        assertInvalid(duplicateReceipt);

        var noReason = new CreateReimbursementRequest("title", null, "explanation", null, null,
                List.of(expense("1.00", true, " ", List.of())));
        assertInvalid(noReason);

        var both = new CreateReimbursementRequest("title", null, "explanation", null, null,
                List.of(expense("1.00", true, "exception", List.of(new CreateReimbursementRequest.Receipt(91L, null)))));
        assertInvalid(both);

        var overflow = new CreateReimbursementRequest("title", null, "explanation", null, null,
                List.of(expense("92233720368547758.08", false, null, List.of())));
        assertInvalid(overflow);
    }

    @Test
    void linksTravelExpenseDatesToApprovedTravelPeriod() {
        when(mapper.findEligibleReimbursementSource(7, 502)).thenReturn(Optional.of(new ReimbursementSourceOption(
                502, "A502", ApplicationType.TRAVEL, "Trip", 10000L, null)));
        when(mapper.findTravelDetail(502)).thenReturn(Optional.of(new TravelDetailRow("trip", "A", "B",
                LocalDate.now().minusDays(3).atStartOfDay(), LocalDate.now().minusDays(1).atTime(23, 0),
                10000, 3, edu.zju.approval.application.draft.TransportMode.RAIL, null)));
        var outsideDate = new CreateReimbursementRequest("title", null, "Trip reimburse", 502L, null,
                List.of(expense("10.00", false, null,
                        List.of(new CreateReimbursementRequest.Receipt(92L, "R-1")), LocalDate.now())));

        assertInvalid(outsideDate);
        verify(mapper, never()).insertApplication(any());
    }

    private void assertInvalid(CreateReimbursementRequest request) {
        assertThatThrownBy(() -> service.createReimbursement(applicant, request))
                .isInstanceOf(ApplicationPortalException.class)
                .extracting(error -> ((ApplicationPortalException) error).reason())
                .isEqualTo(ApplicationPortalException.Reason.INVALID_REQUEST);
    }

    private static ReimbursementSourceOption source(long id) {
        return new ReimbursementSourceOption(id, "A" + id, ApplicationType.PROCUREMENT,
                "Approved purchase", 8000L, null);
    }

    private static CreateReimbursementRequest request() {
        return new CreateReimbursementRequest("Client visit", "work trip", "Meals and transit", 501L,
                null, List.of(
                expense("12.50", false, null,
                        List.of(new CreateReimbursementRequest.Receipt(90L, "INV-90"))),
                expense("27.50", true, "Vendor could not issue a receipt", List.of())));
    }

    private static CreateReimbursementRequest.Expense expense(String amount, boolean noReceipt,
            String exceptionReason, List<CreateReimbursementRequest.Receipt> receipts) {
        return expense(amount, noReceipt, exceptionReason, receipts, LocalDate.now().minusDays(1));
    }

    private static CreateReimbursementRequest.Expense expense(String amount, boolean noReceipt,
            String exceptionReason, List<CreateReimbursementRequest.Receipt> receipts, LocalDate date) {
        return new CreateReimbursementRequest.Expense(ExpenseType.MEALS, date,
                new BigDecimal(amount), "Client meeting", noReceipt, exceptionReason, receipts);
    }
}
