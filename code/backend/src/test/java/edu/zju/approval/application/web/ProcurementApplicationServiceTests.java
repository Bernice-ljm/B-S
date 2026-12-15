package edu.zju.approval.application.web;

import edu.zju.approval.attachment.AttachmentService;
import edu.zju.approval.auth.AuthenticatedUser;
import edu.zju.approval.workflow.submission.WorkflowSubmissionService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProcurementApplicationServiceTests {
    private final ApplicationPortalMapper mapper = mock(ApplicationPortalMapper.class);
    private final AttachmentService attachments = mock(AttachmentService.class);
    private final ApplicationPortalService service = new ApplicationPortalService(
            mapper, mock(WorkflowSubmissionService.class), attachments);
    private final AuthenticatedUser applicant = new AuthenticatedUser(
            7, "applicant", "Applicant", 3L, Set.of("EMPLOYEE"), "ACTIVE");

    @Test
    void createsOneItemDraftAndIgnoresAnyClientSideTotalByCalculatingItsOwn() throws Exception {
        when(mapper.insertApplication(any())).thenAnswer(invocation -> {
            ApplicationCreateRow row = invocation.getArgument(0);
            var id = ApplicationCreateRow.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(row, 41L);
            return 1;
        });
        when(mapper.insertProcurementDetails(eq(41L), eq("reason"), any(), eq(1000L),
                eq(false), eq(null))).thenReturn(1);
        when(mapper.insertProcurementItem(eq(41L), any())).thenReturn(1);
        when(mapper.insertProcurementQuote(eq(41L), any())).thenAnswer(invocation -> {
            ProcurementQuoteRow row = invocation.getArgument(1);
            var id = ProcurementQuoteRow.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(row, 501L);
            return 1;
        });
        when(mapper.setChosenQuote(41, 501L)).thenReturn(1);
        var request = new CreateProcurementRequest("title", null, "reason", LocalDate.now().plusDays(1),
                1000, false, null,
                List.of(new CreateProcurementRequest.Item("item", "spec", new BigDecimal("1.5"),
                        "piece", 200)),
                List.of(new CreateProcurementRequest.Quote("supplier", 300, LocalDate.now(), true,
                        null, "https://example.test/quote")));

        CreatedApplication created = service.createProcurement(applicant, request);

        assertThat(created.id()).isEqualTo(41);
        assertThat(created.totalAmountMinor()).isEqualTo(300L);
        verify(mapper).insertProcurementItem(eq(41L), any());
        verify(mapper).setChosenQuote(41, 501L);
    }
}
