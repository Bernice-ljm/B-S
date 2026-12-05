package edu.zju.approval.workflow.write;

import edu.zju.approval.application.domain.ApplicationType;

import java.time.LocalDateTime;

public record PendingWorkflowTask(long taskId, long nodeId, long instanceId, long applicationId,
                                  String applicationNo, ApplicationType applicationType,
                                  String title, String nodeName, int sequenceNo,
                                  LocalDateTime submittedAt, LocalDateTime createdAt) { }
