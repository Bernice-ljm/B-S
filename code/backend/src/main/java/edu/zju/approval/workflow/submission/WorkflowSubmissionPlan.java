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
                              ApproverResolutionResult.ResolvedApprover approver,
                              boolean firstApplicable) {
        public PlannedNode {
            if (ruleSnapshot == null) throw new IllegalArgumentException("rule snapshot is required");
            if (ruleSnapshot.conditionResult() != (approver != null)) {
                throw new IllegalArgumentException("only applicable nodes may have an approver");
            }
            if (firstApplicable && approver == null) {
                throw new IllegalArgumentException("first applicable node must have an approver");
            }
        }

        public boolean applicable() { return approver != null; }
    }
}
