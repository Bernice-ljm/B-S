package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;

import java.time.LocalDateTime;

public record ApplicationDetailHeader(long id, String applicationNo, ApplicationType applicationType,
                                      long applicantId, String title, String remarks,
                                      Long totalAmountMinor, Long templateVersionId,
                                      Long sourceApplicationId, Long copiedFromApplicationId,
                                      ApplicationStatus status, int rowVersion,
                                      String applicantName, String departmentName,
                                      LocalDateTime submittedAt, LocalDateTime createdAt,
                                      String workflowStatus) { }
