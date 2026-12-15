package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;

import java.time.LocalDateTime;

public record ApplicationSummary(long id, String applicationNo, ApplicationType applicationType,
                                 String title, Long totalAmountMinor, ApplicationStatus status,
                                 int rowVersion, String currentNodeName, LocalDateTime submittedAt,
                                 LocalDateTime createdAt, LocalDateTime completedAt) { }
