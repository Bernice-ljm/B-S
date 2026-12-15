package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.attachment.AttachmentView;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public record ApplicationDetails(long id, long applicantId, String applicationNo, ApplicationType applicationType,
                                 String title, String remarks, Long totalAmountMinor,
                                 Long templateVersionId, Long sourceApplicationId,
                                 ApplicationStatus status, int rowVersion, String applicantName,
                                 String departmentName, LocalDateTime submittedAt,
                                 LocalDateTime createdAt, String workflowStatus,
                                 ProcurementView procurement, TravelView travel,
                                 ReimbursementView reimbursement,
                                 Map<String, String> customFields,
                                 List<WorkflowProgressItem> progress,
                                 List<ApprovalHistoryItem> history,
                                 List<AttachmentView> attachments) { }
