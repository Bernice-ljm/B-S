package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;

public record CreatedApplication(long id, String applicationNo, ApplicationType applicationType,
                                 ApplicationStatus status, int rowVersion, Long totalAmountMinor) { }
