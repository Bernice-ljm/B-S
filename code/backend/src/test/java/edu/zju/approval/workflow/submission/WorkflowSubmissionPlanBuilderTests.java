package edu.zju.approval.workflow.submission;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.Application;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.application.draft.ApplicationDraftAggregate;
import edu.zju.approval.application.draft.TravelDetails;
import edu.zju.approval.application.draft.TravelDraft;
import edu.zju.approval.application.draft.TransportMode;
import edu.zju.approval.workflow.approver.ApproverResolutionDiagnostics;
import edu.zju.approval.workflow.approver.ApproverResolutionResult;
import edu.zju.approval.workflow.approver.ApproverResolver;
import edu.zju.approval.workflow.definition.DefaultFixedWorkflowRegistry;
import edu.zju.approval.workflow.definition.WorkflowDefinitionResolver;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkflowSubmissionPlanBuilderTests {
    private static final Instant EFFECTIVE_AT = Instant.parse("2026-12-04T08:30:15Z");

    @Test
    void resolvesEveryApplicableNodeAndMarksOnlyTheFirstForTaskCreation() {
        var definitionResolver = mock(WorkflowDefinitionResolver.class);
        var approverResolver = mock(ApproverResolver.class);
        var definition = new DefaultFixedWorkflowRegistry().currentFor(ApplicationType.PROCUREMENT);
        when(definitionResolver.resolveForNewSubmission(ApplicationType.PROCUREMENT, null, 7L))
                .thenReturn(definition);
        when(approverResolver.resolve(any())).thenReturn(success(31L), success(32L));
        var mapper = new ObjectMapper().findAndRegisterModules();
        var builder = new WorkflowSubmissionPlanBuilder(definitionResolver, approverResolver,
                new WorkflowSnapshotCodec(mapper), mapper);

        WorkflowSubmissionPlan plan = builder.build(draft(ApplicationType.PROCUREMENT), EFFECTIVE_AT);

        assertThat(plan.nodes()).hasSize(2).allMatch(WorkflowSubmissionPlan.PlannedNode::applicable);
        assertThat(plan.nodes()).extracting(WorkflowSubmissionPlan.PlannedNode::firstApplicable)
                .containsExactly(true, false);
        assertThat(plan.nodes()).extracting(node -> node.approver().userId())
                .containsExactly(31L, 32L);
        assertThat(plan.definitionSnapshot().effectiveAt()).isEqualTo(EFFECTIVE_AT);
    }

    @Test
    void failureAtALaterNodeRejectsTheWholePlan() {
        var definitionResolver = mock(WorkflowDefinitionResolver.class);
        var approverResolver = mock(ApproverResolver.class);
        var definition = new DefaultFixedWorkflowRegistry().currentFor(ApplicationType.REIMBURSEMENT);
        when(definitionResolver.resolveForNewSubmission(ApplicationType.REIMBURSEMENT, null, 7L))
                .thenReturn(definition);
        when(approverResolver.resolve(any())).thenReturn(success(31L),
                new ApproverResolutionResult.Failure(
                        ApproverResolutionResult.FailureReason.AMBIGUOUS_CANDIDATES,
                        ApproverResolutionDiagnostics.notEvaluated(List.of())));
        var mapper = new ObjectMapper().findAndRegisterModules();
        var builder = new WorkflowSubmissionPlanBuilder(definitionResolver, approverResolver,
                new WorkflowSnapshotCodec(mapper), mapper);

        assertThatThrownBy(() -> builder.build(draft(ApplicationType.REIMBURSEMENT), EFFECTIVE_AT))
                .isInstanceOf(WorkflowSubmissionException.class)
                .extracting(error -> ((WorkflowSubmissionException) error).reason())
                .isEqualTo(WorkflowSubmissionException.Reason.APPROVER_RESOLUTION_FAILED);
    }

    private static ApproverResolutionResult.Success success(long userId) {
        var reference = new ApproverResolutionDiagnostics.CandidateReference(userId,
                ApproverResolutionResult.SourceType.DIRECT_USER, null);
        return new ApproverResolutionResult.Success(
                List.of(new ApproverResolutionResult.ResolvedApprover(userId,
                        ApproverResolutionResult.SourceType.DIRECT_USER, null, 1)),
                ApproverResolutionDiagnostics.notEvaluated(List.of(reference)));
    }

    private static ApplicationDraftAggregate draft(ApplicationType type) {
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 8, 0);
        var application = new Application(10L, "APP-10", type, 5L, 7L, "title", null,
                100L, null, null, ApplicationStatus.DRAFT, null, now, now, 3);
        // Fixed workflow conditions are ALWAYS. The concrete draft subtype is irrelevant to
        // condition evaluation, while the aggregate still represents a structurally loaded draft.
        var content = new TravelDraft(new TravelDetails(10L, "purpose", "A", "B", now,
                now.plusDays(1), 100L, 2, TransportMode.RAIL, null), List.of(), List.of());
        return new ApplicationDraftAggregate(application, content);
    }
}
