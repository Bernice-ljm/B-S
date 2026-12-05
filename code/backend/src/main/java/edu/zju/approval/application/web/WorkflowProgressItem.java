package edu.zju.approval.application.web;

import java.time.LocalDateTime;

public record WorkflowProgressItem(long nodeId, int sequenceNo, String nodeName, String status,
                                   Long assigneeId, String assigneeName, Long taskId, String taskStatus,
                                   String opinion, LocalDateTime actedAt) { }
