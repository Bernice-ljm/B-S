package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationStatus;

import java.time.Instant;

public record WithdrawApplicationResult(long applicationId, long workflowInstanceId,
                                        ApplicationStatus status, int rowVersion,
                                        Instant withdrawnAt) { }
