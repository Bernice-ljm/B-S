package edu.zju.approval.workflow.definition;

import edu.zju.approval.workflow.runtime.ApprovalMode;

public record WorkflowNodeDefinition(WorkflowNodeReference reference, int sequenceNo, String nodeName,
                                     ApprovalMode approvalMode, ApproverRuleDefinition approverRule,
                                     ConditionRuleSource conditionRule) {
}
