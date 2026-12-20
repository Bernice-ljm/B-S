package edu.zju.approval.workflow.submission;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.draft.ApplicationDraftAggregate;
import edu.zju.approval.application.draft.CustomApplicationDraft;
import edu.zju.approval.workflow.approver.ApproverResolutionRequest;
import edu.zju.approval.workflow.approver.ApproverResolutionResult;
import edu.zju.approval.workflow.approver.ApproverResolver;
import edu.zju.approval.workflow.definition.WorkflowDefinitionResolver;
import edu.zju.approval.workflow.definition.condition.ConditionEvaluationContext;
import edu.zju.approval.workflow.definition.condition.ConditionEvaluator;
import edu.zju.approval.workflow.definition.condition.ConditionExpression;
import edu.zju.approval.workflow.definition.condition.ConditionExpressionParser;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.List;

import static edu.zju.approval.workflow.submission.WorkflowSubmissionException.Reason;

@Component
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public final class WorkflowSubmissionPlanBuilder {
    private final WorkflowDefinitionResolver definitionResolver;
    private final ApproverResolver approverResolver;
    private final WorkflowSnapshotCodec snapshotCodec;
    private final ConditionExpressionParser conditionParser;
    private final ConditionEvaluator conditionEvaluator = new ConditionEvaluator();

    public WorkflowSubmissionPlanBuilder(WorkflowDefinitionResolver definitionResolver,
                                         ApproverResolver approverResolver,
                                         WorkflowSnapshotCodec snapshotCodec,
                                         ObjectMapper objectMapper) {
        this.definitionResolver = definitionResolver;
        this.approverResolver = approverResolver;
        this.snapshotCodec = snapshotCodec;
        this.conditionParser = new ConditionExpressionParser(objectMapper);
    }

    public WorkflowSubmissionPlan build(ApplicationDraftAggregate draft, Instant effectiveAt) {
        if (draft == null || effectiveAt == null) throw new IllegalArgumentException("draft and time are required");
        var application = draft.application();
        var definition = definitionResolver.resolveForNewSubmission(application.applicationType(),
                application.templateVersionId(), application.departmentId());
        var frozenDefinition = snapshotCodec.freezeDefinition(definition, effectiveAt);
        var planned = new ArrayList<WorkflowSubmissionPlan.PlannedNode>();
        boolean foundFirst = false;
        for (var node : definition.nodes()) {
            ConditionExpression expression = conditionParser.parse(node.conditionRule(), definition.conditionFields());
            var context = draft.content() instanceof CustomApplicationDraft custom
                    ? ConditionEvaluationContext.fromDraft(definition, custom, expression)
                    : ConditionEvaluationContext.fromFieldValues(definition.conditionFields(), Map.of(), expression);
            boolean applies = conditionEvaluator.evaluate(expression, context);
            List<ApproverResolutionResult.ResolvedApprover> approvers = List.of();
            boolean first = false;
            if (applies) {
                var resolution = approverResolver.resolve(new ApproverResolutionRequest(node.approverRule(),
                        node.approvalMode(), application.applicantId(), application.departmentId(), effectiveAt));
                if (resolution instanceof ApproverResolutionResult.Failure failure) {
                    throw new WorkflowSubmissionException(Reason.APPROVER_RESOLUTION_FAILED,
                            "approver resolution failed at node " + node.sequenceNo() + ": " + failure.reason());
                }
                approvers = ((ApproverResolutionResult.Success) resolution).approvers();
                int minimum = node.approvalMode() == edu.zju.approval.workflow.runtime.ApprovalMode.SINGLE ? 1 : 2;
                if (approvers.size() < minimum
                        || (node.approvalMode() == edu.zju.approval.workflow.runtime.ApprovalMode.SINGLE
                        && approvers.size() != 1)) {
                    throw new WorkflowSubmissionException(Reason.APPROVER_CARDINALITY_INVALID,
                            "node " + node.sequenceNo() + " has invalid approver cardinality for "
                                    + node.approvalMode());
                }
                first = !foundFirst;
                foundFirst = true;
            }
            planned.add(new WorkflowSubmissionPlan.PlannedNode(
                    snapshotCodec.freezeRule(frozenDefinition, node, applies), approvers, first));
        }
        if (!foundFirst) {
            throw new WorkflowSubmissionException(Reason.NO_APPLICABLE_NODE,
                    "workflow definition has no applicable node");
        }
        return new WorkflowSubmissionPlan(frozenDefinition, planned);
    }
}
