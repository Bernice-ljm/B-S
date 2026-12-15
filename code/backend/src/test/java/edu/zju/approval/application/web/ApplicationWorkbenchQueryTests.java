package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.attachment.AttachmentService;
import edu.zju.approval.auth.AuthenticatedUser;
import edu.zju.approval.workflow.submission.WorkflowSubmissionService;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ApplicationWorkbenchQueryTests {
    private final ApplicationPortalMapper mapper = mock(ApplicationPortalMapper.class);
    private final ApplicationPortalService service = new ApplicationPortalService(mapper,
            mock(WorkflowSubmissionService.class), mock(AttachmentService.class));
    private final AuthenticatedUser actor = new AuthenticatedUser(
            41, "employee", "Employee", 3L, Set.of("EMPLOYEE"), "ACTIVE");

    @Test
    void mineUsesAuthenticatedApplicantAndIdenticalFiltersForRowsAndCount() {
        when(mapper.findMine(anyLong(), any(), any(), any(), any(), any(), anyInt(), anyLong()))
                .thenReturn(List.of());
        when(mapper.countMine(anyLong(), any(), any(), any(), any(), any())).thenReturn(0L);

        var result = service.mine(actor, 2, 20, "APPROVED", "TRAVEL", "  A-102  ",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 15));

        assertThat(result.page()).isEqualTo(2);
        verify(mapper).findMine(41L, ApplicationStatus.APPROVED, ApplicationType.TRAVEL, "A-102",
                LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 16, 0, 0), 20, 40L);
        verify(mapper).countMine(41L, ApplicationStatus.APPROVED, ApplicationType.TRAVEL, "A-102",
                LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 16, 0, 0));
    }

    @Test
    void mineRejectsIncompleteDateRangeBeforeQuerying() {
        assertThatThrownBy(() -> service.mine(actor, 0, 20, null, null, null,
                LocalDate.of(2026, 12, 1), null))
                .isInstanceOf(ApplicationPortalException.class);
        verifyNoInteractions(mapper);
    }
}
