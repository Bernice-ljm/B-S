package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationType;

import java.time.LocalDateTime;

public record ReimbursementSourceOption(long id, String applicationNo, ApplicationType applicationType,
                                        String title, long sourceBudgetMinor, LocalDateTime approvedAt) { }
