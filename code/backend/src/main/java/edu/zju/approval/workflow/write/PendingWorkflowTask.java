package edu.zju.approval.workflow.write;

import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.workflow.runtime.WorkflowTaskStatus;

import java.time.LocalDateTime;

public record PendingWorkflowTask(long taskId, long nodeId, long instanceId, long applicationId,
                                  String applicationNo, ApplicationType applicationType,
                                  String title, long applicantId, String applicantName,
                                  String nodeName, int sequenceNo, WorkflowTaskStatus taskStatus,
                                  LocalDateTime submittedAt, LocalDateTime taskCreatedAt) { }
