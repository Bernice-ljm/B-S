package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationType;

public final class ApplicationCreateRow {
    private Long id;
    private final String applicationNo;
    private final ApplicationType applicationType;
    private final long applicantId;
    private final long departmentId;
    private final String title;
    private final String remarks;
    private final Long totalAmountMinor;
    private final Long templateVersionId;
    private final Long sourceApplicationId;
    private final Long copiedFromApplicationId;

    public ApplicationCreateRow(String applicationNo, ApplicationType applicationType,
                                long applicantId, long departmentId, String title,
                                String remarks, Long totalAmountMinor, Long templateVersionId) {
        this(applicationNo, applicationType, applicantId, departmentId, title, remarks,
                totalAmountMinor, templateVersionId, null, null);
    }

    public ApplicationCreateRow(String applicationNo, ApplicationType applicationType,
                                long applicantId, long departmentId, String title,
                                String remarks, Long totalAmountMinor, Long templateVersionId,
                                Long sourceApplicationId) {
        this(applicationNo, applicationType, applicantId, departmentId, title, remarks,
                totalAmountMinor, templateVersionId, sourceApplicationId, null);
    }

    public ApplicationCreateRow(String applicationNo, ApplicationType applicationType,
                                long applicantId, long departmentId, String title,
                                String remarks, Long totalAmountMinor, Long templateVersionId,
                                Long sourceApplicationId, Long copiedFromApplicationId) {
        this.applicationNo = applicationNo;
        this.applicationType = applicationType;
        this.applicantId = applicantId;
        this.departmentId = departmentId;
        this.title = title;
        this.remarks = remarks;
        this.totalAmountMinor = totalAmountMinor;
        this.templateVersionId = templateVersionId;
        this.sourceApplicationId = sourceApplicationId;
        this.copiedFromApplicationId = copiedFromApplicationId;
    }

    public Long getId() { return id; }
    public String getApplicationNo() { return applicationNo; }
    public ApplicationType getApplicationType() { return applicationType; }
    public long getApplicantId() { return applicantId; }
    public long getDepartmentId() { return departmentId; }
    public String getTitle() { return title; }
    public String getRemarks() { return remarks; }
    public Long getTotalAmountMinor() { return totalAmountMinor; }
    public Long getTemplateVersionId() { return templateVersionId; }
    public Long getSourceApplicationId() { return sourceApplicationId; }
    public Long getCopiedFromApplicationId() { return copiedFromApplicationId; }
}
