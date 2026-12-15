package edu.zju.approval.workflow.action;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.workflow.runtime.WorkflowTaskStatus;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;
import edu.zju.approval.workflow.write.WorkflowWriteMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class WorkflowTaskWorkbenchQueryTests {
    private final WorkflowWriteMapper mapper = mock(WorkflowWriteMapper.class);
    private final WorkflowTaskActionService service = new WorkflowTaskActionService(
            mapper, mock(WorkflowSnapshotCodec.class), new ObjectMapper(), Clock.systemUTC());

    @Test
    void pendingUsesAuthenticatedAssigneeAndSameFiltersForRowsAndCount() {
        when(mapper.findPendingTasks(anyLong(), any(), any(), any(), any(), any(), anyInt(), anyLong()))
                .thenReturn(List.of());
        when(mapper.countPendingTasks(anyLong(), any(), any(), any(), any(), any())).thenReturn(0L);

        var result = service.pending(73, 1, 10, "PROCUREMENT", " Alice ", " PO-7 ",
                LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 3));

        assertThat(result.page()).isEqualTo(1);
        verify(mapper).findPendingTasks(73, ApplicationType.PROCUREMENT, "Alice", "PO-7",
                LocalDateTime.of(2026, 12, 2, 0, 0), LocalDateTime.of(2026, 12, 4, 0, 0), 10, 10L);
        verify(mapper).countPendingTasks(73, ApplicationType.PROCUREMENT, "Alice", "PO-7",
                LocalDateTime.of(2026, 12, 2, 0, 0), LocalDateTime.of(2026, 12, 4, 0, 0));
    }

    @Test
    void completedUsesAuthenticatedActorAndActualActionRange() {
        when(mapper.findHandledTasks(anyLong(), any(), any(), any(), any(), any(), anyInt(), anyLong()))
                .thenReturn(List.of());
        when(mapper.countHandledTasks(anyLong(), any(), any(), any(), any(), any())).thenReturn(0L);

        service.completed(88, 0, 50, "REIMBURSEMENT", "REJECTED", "R-9",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));

        verify(mapper).findHandledTasks(88, ApplicationType.REIMBURSEMENT, WorkflowTaskStatus.REJECTED, "R-9",
                LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2026, 12, 1, 0, 0), 50, 0L);
        verify(mapper).countHandledTasks(88, ApplicationType.REIMBURSEMENT, WorkflowTaskStatus.REJECTED, "R-9",
                LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2026, 12, 1, 0, 0));
    }

    @Test
    void completedRejectsNonHandledTaskStatus() {
        assertThatThrownBy(() -> service.completed(88, 0, 20, null, "CANCELLED", null, null, null))
                .isInstanceOf(WorkflowTaskActionException.class)
                .extracting(error -> ((WorkflowTaskActionException) error).reason())
                .isEqualTo(WorkflowTaskActionException.Reason.INVALID_QUERY);
        verifyNoInteractions(mapper);
    }
}
