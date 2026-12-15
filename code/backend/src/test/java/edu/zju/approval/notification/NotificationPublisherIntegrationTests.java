package edu.zju.approval.notification;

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
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;
import edu.zju.approval.workflow.submission.SubmitApplicationCommand;
import edu.zju.approval.workflow.submission.WorkflowSubmissionPlan;
import edu.zju.approval.workflow.submission.WorkflowSubmissionPlanBuilder;
import edu.zju.approval.workflow.submission.WorkflowSubmissionService;
import edu.zju.approval.workflow.write.*;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationPublisherIntegrationTests {
    @Test
    void submissionNotifiesOnlyFrozenFirstApproverAndApplicant() {
        var mapper=mock(WorkflowWriteMapper.class); var repository=mock(ApplicationDraftRepository.class);
        var validator=mock(edu.zju.approval.workflow.submission.SubmissionDraftValidator.class);
        var builder=mock(WorkflowSubmissionPlanBuilder.class); var notifications=mock(NotificationPublisher.class);
        var json=new ObjectMapper().findAndRegisterModules(); var codec=new WorkflowSnapshotCodec(json);
        Instant now=Instant.parse("2026-12-14T06:00:00Z");
        var service=new WorkflowSubmissionService(mapper,repository,validator,builder,codec,json,
                Clock.fixed(now,ZoneOffset.UTC),notifications);
        when(mapper.lockApplication(10)).thenReturn(Optional.of(new LockedApplication(10,"APP-10",
                ApplicationType.TRAVEL,5,7,ApplicationStatus.DRAFT,null,null,3,null)));
        when(mapper.lockIdempotencyRecord(5,WorkflowSubmissionService.OPERATION,"submit-10")).thenReturn(Optional.empty());
        LocalDateTime local=LocalDateTime.ofInstant(now,ZoneOffset.UTC);
        var application=new Application(10L,"APP-10",ApplicationType.TRAVEL,5,7,"travel",null,100L,null,null,
                ApplicationStatus.DRAFT,null,local,local,3);
        var draft=new ApplicationDraftAggregate(application,new TravelDraft(new TravelDetails(10L,"purpose","A","B",
                local,local.plusDays(1),100,2,TransportMode.RAIL,null),List.of(),List.of()));
        when(repository.getDraft(10)).thenReturn(draft);
        var definition=new DefaultFixedWorkflowRegistry().currentFor(ApplicationType.TRAVEL);
        var frozen=codec.freezeDefinition(definition,now); var plans=new java.util.ArrayList<WorkflowSubmissionPlan.PlannedNode>();
        for(int i=0;i<definition.nodes().size();i++) plans.add(new WorkflowSubmissionPlan.PlannedNode(
                codec.freezeRule(frozen,definition.nodes().get(i),true),new ApproverResolutionResult.ResolvedApprover(
                31L+i,ApproverResolutionResult.SourceType.DIRECT_USER,null,1),i==0));
        when(builder.build(draft,now)).thenReturn(new WorkflowSubmissionPlan(frozen,plans));
        var ids=new AtomicLong(100); when(mapper.insertIdempotencyRecord(any())).thenAnswer(i->{((CreateIdempotencyRecordCommand)i.getArgument(0)).setId(ids.incrementAndGet());return 1;});
        when(mapper.insertWorkflowInstance(any())).thenAnswer(i->{((CreateWorkflowInstanceCommand)i.getArgument(0)).setId(ids.incrementAndGet());return 1;});
        when(mapper.insertWorkflowNode(any())).thenAnswer(i->{((CreateWorkflowNodeCommand)i.getArgument(0)).setId(ids.incrementAndGet());return 1;});
        when(mapper.insertAssigneeSnapshot(any())).thenAnswer(i->{((CreateAssigneeSnapshotCommand)i.getArgument(0)).setId(ids.incrementAndGet());return 1;});
        when(mapper.insertTask(any())).thenAnswer(i->{((CreateWorkflowTaskCommand)i.getArgument(0)).setId(ids.incrementAndGet());return 1;});
        when(mapper.updateWorkflowInstance(anyLong(),any(),anyInt(),any(),anyLong(),any(),any())).thenReturn(1);
        when(mapper.updateApplicationStatus(anyLong(),any(),anyInt(),any(),any(),any())).thenReturn(1);
        when(mapper.insertApprovalLog(any())).thenReturn(1); when(mapper.completeIdempotencyRecord(anyLong(),anyString(),any())).thenReturn(1);

        service.submit(5,new SubmitApplicationCommand(10,3,"submit-10"));

        verify(notifications).taskAssigned(eq(31L),eq(10L),anyLong());
        verify(notifications).applicationEvent(5,10,NotificationType.APPLICATION_SUBMITTED,"submit-10");
        verifyNoMoreInteractions(notifications);
    }
}
