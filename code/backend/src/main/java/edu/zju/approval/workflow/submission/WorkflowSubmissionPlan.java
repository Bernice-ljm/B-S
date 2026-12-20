package edu.zju.approval.workflow.submission;

import edu.zju.approval.workflow.approver.ApproverResolutionResult;
import edu.zju.approval.workflow.snapshot.WorkflowDefinitionSnapshot;
import edu.zju.approval.workflow.snapshot.WorkflowNodeRuleSnapshot;

import java.util.List;

public record WorkflowSubmissionPlan(WorkflowDefinitionSnapshot definitionSnapshot,
                                     List<PlannedNode> nodes) {
    public WorkflowSubmissionPlan {
        if (definitionSnapshot == null || nodes == null || nodes.isEmpty()) {
            throw new IllegalArgumentException("submission plan requires a definition and nodes");
        }
        nodes = List.copyOf(nodes);
        if (nodes.stream().filter(PlannedNode::firstApplicable).count() != 1) {
            throw new IllegalArgumentException("submission plan requires exactly one first applicable node");
        }
    }

    public PlannedNode firstApplicableNode() {
        return nodes.stream().filter(PlannedNode::firstApplicable).findFirst().orElseThrow();
    }

    public record PlannedNode(WorkflowNodeRuleSnapshot ruleSnapshot,
                              List<ApproverResolutionResult.ResolvedApprover> approvers,
                              boolean firstApplicable) {
        public PlannedNode(WorkflowNodeRuleSnapshot ruleSnapshot,
                           ApproverResolutionResult.ResolvedApprover approver,
                           boolean firstApplicable) {
            this(ruleSnapshot, approver == null ? List.of() : List.of(approver), firstApplicable);
        }

        public PlannedNode {
            if (ruleSnapshot == null) throw new IllegalArgumentException("rule snapshot is required");
            approvers = List.copyOf(approvers == null ? List.of() : approvers);
            if (ruleSnapshot.conditionResult() != !approvers.isEmpty()) {
                throw new IllegalArgumentException("only applicable nodes may have approvers");
            }
            if (firstApplicable && approvers.isEmpty()) {
                throw new IllegalArgumentException("first applicable node must have approvers");
            }
        }

        public boolean applicable() { return !approvers.isEmpty(); }

        /** Compatibility accessor for legacy single-approver callers. */
        public ApproverResolutionResult.ResolvedApprover approver() {
            if (approvers.size() != 1) {
                throw new IllegalStateException("node does not have exactly one approver");
            }
            return approvers.getFirst();
        }
    }
}
