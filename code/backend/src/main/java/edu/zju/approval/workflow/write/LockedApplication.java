package edu.zju.approval.workflow.write;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;

import java.time.LocalDateTime;

public record LockedApplication(long id, String applicationNo, ApplicationType applicationType,
                                long applicantId, long departmentId, ApplicationStatus status,
                                Long templateVersionId, Long sourceApplicationId, int rowVersion,
                                LocalDateTime submittedAt) { }
