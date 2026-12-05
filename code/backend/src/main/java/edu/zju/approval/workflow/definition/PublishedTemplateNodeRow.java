package edu.zju.approval.workflow.definition;

public record PublishedTemplateNodeRow(long id, long templateVersionId, int sequenceNo,
                                       String nodeName, String approvalMode, String dutyKey,
                                       String assigneeRule, String conditionRule) {
}
