package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public record ApplicationDetails(long id, String applicationNo, ApplicationType applicationType,
                                 String title, String remarks, Long totalAmountMinor,
                                 ApplicationStatus status, int rowVersion, String applicantName,
                                 String departmentName, LocalDateTime submittedAt,
                                 LocalDateTime createdAt, String workflowStatus,
                                 ProcurementView procurement, Map<String, String> customFields,
                                 List<WorkflowProgressItem> progress,
                                 List<ApprovalHistoryItem> history) { }
