package edu.zju.approval.workflow.submission;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.Application;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.application.draft.ApplicationDraftAggregate;
import edu.zju.approval.application.draft.ApplicationDraftRepository;
import edu.zju.approval.application.draft.TravelDetails;
import edu.zju.approval.application.draft.TravelDraft;
import edu.zju.approval.application.draft.TransportMode;
import edu.zju.approval.workflow.approver.ApproverResolutionResult;
import edu.zju.approval.workflow.definition.DefaultFixedWorkflowRegistry;
import edu.zju.approval.workflow.runtime.IdempotencyStatus;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;
import edu.zju.approval.workflow.write.CreateAssigneeSnapshotCommand;
import edu.zju.approval.workflow.write.CreateIdempotencyRecordCommand;
import edu.zju.approval.workflow.write.CreateWorkflowInstanceCommand;
import edu.zju.approval.workflow.write.CreateWorkflowNodeCommand;
import edu.zju.approval.workflow.write.CreateWorkflowTaskCommand;
import edu.zju.approval.workflow.write.LockedApplication;
import edu.zju.approval.workflow.write.LockedIdempotencyRecord;
import edu.zju.approval.workflow.write.WorkflowWriteMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkflowSubmissionServiceTests {
    private static final Instant NOW = Instant.parse("2026-12-04T08:30:15Z");

    @Test
    void persistsAllNodesAndSnapshotsButCreatesOnlyTheFirstTask() {
        Fixture fixture = fixture();

        SubmitApplicationResult result = fixture.service.submit(5L,
                new SubmitApplicationCommand(10L, 3, "submit-10"));

        assertThat(result.applicationStatus()).isEqualTo(ApplicationStatus.IN_APPROVAL);
        assertThat(result.submittedAt()).isEqualTo(NOW);
        verify(fixture.mapper).insertWorkflowInstance(any());
        verify(fixture.mapper, org.mockito.Mockito.times(2)).insertWorkflowNode(any());
        verify(fixture.mapper, org.mockito.Mockito.times(2)).insertAssigneeSnapshot(any());
        verify(fixture.mapper, org.mockito.Mockito.times(1)).insertTask(any());
        verify(fixture.mapper).updateApplicationStatus(10L, ApplicationStatus.DRAFT, 3,
                ApplicationStatus.IN_APPROVAL, LocalDateTime.ofInstant(NOW, ZoneOffset.UTC),
                LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        verify(fixture.mapper).completeIdempotencyRecord(anyLong(), anyString(),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class));
    }

    @Test
    void completedIdempotencyRecordReturnsSavedResultWithoutBuildingAnotherPlan() throws Exception {
        Fixture fixture = fixture();
        var expected = new SubmitApplicationResult(10L, 101L, 201L, 301L,
                ApplicationStatus.IN_APPROVAL, NOW);
        String saved = fixture.objectMapper.writeValueAsString(expected);
        when(fixture.mapper.lockApplication(10L)).thenReturn(Optional.of(locked(ApplicationStatus.IN_APPROVAL)));
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest("SUBMIT_APPLICATION\n10\n3".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        when(fixture.mapper.lockIdempotencyRecord(5L, WorkflowSubmissionService.OPERATION, "submit-10"))
                .thenReturn(Optional.of(new LockedIdempotencyRecord(91L, 5L,
                        WorkflowSubmissionService.OPERATION, "submit-10", 10L, 3, hash,
                        IdempotencyStatus.SUCCEEDED, saved, LocalDateTime.now(), LocalDateTime.now())));

        assertThat(fixture.service.submit(5L, new SubmitApplicationCommand(10L, 3, "submit-10")))
                .isEqualTo(expected);
        verify(fixture.planBuilder, never()).build(any(), any());
        verify(fixture.mapper, never()).insertWorkflowInstance(any());
    }

    @Test
    void planFailureOccursBeforeAnyWorkflowOrApplicationWrite() {
        Fixture fixture = fixture();
        when(fixture.planBuilder.build(any(), any())).thenThrow(new WorkflowSubmissionException(
                WorkflowSubmissionException.Reason.APPROVER_RESOLUTION_FAILED, "later node failed"));

        assertThatThrownBy(() -> fixture.service.submit(5L,
                new SubmitApplicationCommand(10L, 3, "submit-10")))
                .isInstanceOf(WorkflowSubmissionException.class);
        verify(fixture.mapper, never()).insertIdempotencyRecord(any());
        verify(fixture.mapper, never()).insertWorkflowInstance(any());
        verify(fixture.mapper, never()).updateApplicationStatus(anyLong(), any(),
                org.mockito.ArgumentMatchers.anyInt(), any(), any(), any());
    }

    private static Fixture fixture() {
        var mapper = mock(WorkflowWriteMapper.class);
        var repository = mock(ApplicationDraftRepository.class);
        var draftValidator = mock(SubmissionDraftValidator.class);
        var planBuilder = mock(WorkflowSubmissionPlanBuilder.class);
        var objectMapper = new ObjectMapper().findAndRegisterModules();
        var codec = new WorkflowSnapshotCodec(objectMapper);
        var service = new WorkflowSubmissionService(mapper, repository, draftValidator, planBuilder, codec,
                objectMapper, Clock.fixed(NOW, ZoneOffset.UTC));
        when(mapper.lockApplication(10L)).thenReturn(Optional.of(locked(ApplicationStatus.DRAFT)));
        when(mapper.lockIdempotencyRecord(5L, WorkflowSubmissionService.OPERATION, "submit-10"))
                .thenReturn(Optional.empty());
        var draft = draft();
        when(repository.getDraft(10L)).thenReturn(draft);
        when(planBuilder.build(draft, NOW)).thenReturn(plan(codec));
        AtomicLong ids = new AtomicLong(100L);
        when(mapper.insertIdempotencyRecord(any())).thenAnswer(invocation -> {
            ((CreateIdempotencyRecordCommand) invocation.getArgument(0)).setId(ids.incrementAndGet()); return 1;
        });
        when(mapper.insertWorkflowInstance(any())).thenAnswer(invocation -> {
            ((CreateWorkflowInstanceCommand) invocation.getArgument(0)).setId(ids.incrementAndGet()); return 1;
        });
        when(mapper.insertWorkflowNode(any())).thenAnswer(invocation -> {
            ((CreateWorkflowNodeCommand) invocation.getArgument(0)).setId(ids.incrementAndGet()); return 1;
        });
        when(mapper.insertAssigneeSnapshot(any())).thenAnswer(invocation -> {
            ((CreateAssigneeSnapshotCommand) invocation.getArgument(0)).setId(ids.incrementAndGet()); return 1;
        });
        when(mapper.insertTask(any())).thenAnswer(invocation -> {
            ((CreateWorkflowTaskCommand) invocation.getArgument(0)).setId(ids.incrementAndGet()); return 1;
        });
        when(mapper.updateWorkflowInstance(anyLong(), any(), org.mockito.ArgumentMatchers.anyInt(),
                any(), anyLong(), any(), any())).thenReturn(1);
        when(mapper.updateApplicationStatus(anyLong(), any(), org.mockito.ArgumentMatchers.anyInt(),
                any(), any(), any())).thenReturn(1);
        when(mapper.insertApprovalLog(any())).thenReturn(1);
        when(mapper.completeIdempotencyRecord(anyLong(), anyString(), any())).thenReturn(1);
        return new Fixture(mapper, planBuilder, service, objectMapper);
    }

    private static WorkflowSubmissionPlan plan(WorkflowSnapshotCodec codec) {
        var definition = new DefaultFixedWorkflowRegistry().currentFor(ApplicationType.PROCUREMENT);
        var frozen = codec.freezeDefinition(definition, NOW);
        var nodes = new java.util.ArrayList<WorkflowSubmissionPlan.PlannedNode>();
        for (int i = 0; i < definition.nodes().size(); i++) {
            var approver = new ApproverResolutionResult.ResolvedApprover(31L + i,
                    ApproverResolutionResult.SourceType.DIRECT_USER, null, 1);
            nodes.add(new WorkflowSubmissionPlan.PlannedNode(
                    codec.freezeRule(frozen, definition.nodes().get(i), true), approver, i == 0));
        }
        return new WorkflowSubmissionPlan(frozen, nodes);
    }

    private static ApplicationDraftAggregate draft() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 8, 0);
        var application = new Application(10L, "APP-10", ApplicationType.PROCUREMENT, 5L, 7L,
                "title", null, 100L, null, null, ApplicationStatus.DRAFT, null, now, now, 3);
        return new ApplicationDraftAggregate(application, new TravelDraft(
                new TravelDetails(10L, "purpose", "A", "B", now, now.plusDays(1), 100L, 2,
                        TransportMode.RAIL, null), List.of(), List.of()));
    }

    private static LockedApplication locked(ApplicationStatus status) {
        return new LockedApplication(10L, "APP-10", ApplicationType.PROCUREMENT, 5L, 7L,
                status, null, null, 3, status == ApplicationStatus.DRAFT ? null : LocalDateTime.now());
    }

    private record Fixture(WorkflowWriteMapper mapper, WorkflowSubmissionPlanBuilder planBuilder,
                           WorkflowSubmissionService service, ObjectMapper objectMapper) { }
}
