package edu.zju.approval.application.draft;

import edu.zju.approval.application.domain.Application;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;

import java.time.LocalDateTime;

public record ApplicationDraftHeader(
        Long id,
        String applicationNo,
        ApplicationType applicationType,
        long applicantId,
        long departmentId,
        String title,
        String remarks,
        Long totalAmountMinor,
        Long templateVersionId,
        Long sourceApplicationId,
        ApplicationStatus status,
        int rowVersion,
        LocalDateTime submittedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        boolean procurementDetailsPresent,
        boolean travelDetailsPresent,
        boolean reimbursementDetailsPresent) {

    Application toApplication() {
        return new Application(id, applicationNo, applicationType, applicantId, departmentId,
                title, remarks, totalAmountMinor, templateVersionId, sourceApplicationId,
                status, submittedAt, createdAt, updatedAt, rowVersion);
    }
}
