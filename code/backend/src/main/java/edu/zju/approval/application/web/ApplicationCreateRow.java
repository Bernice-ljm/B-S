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
    private final long totalAmountMinor;
    private final Long templateVersionId;

    public ApplicationCreateRow(String applicationNo, ApplicationType applicationType,
                                long applicantId, long departmentId, String title,
                                String remarks, long totalAmountMinor, Long templateVersionId) {
        this.applicationNo = applicationNo;
        this.applicationType = applicationType;
        this.applicantId = applicantId;
        this.departmentId = departmentId;
        this.title = title;
        this.remarks = remarks;
        this.totalAmountMinor = totalAmountMinor;
        this.templateVersionId = templateVersionId;
    }

    public Long getId() { return id; }
    public String getApplicationNo() { return applicationNo; }
    public ApplicationType getApplicationType() { return applicationType; }
    public long getApplicantId() { return applicantId; }
    public long getDepartmentId() { return departmentId; }
    public String getTitle() { return title; }
    public String getRemarks() { return remarks; }
    public long getTotalAmountMinor() { return totalAmountMinor; }
    public Long getTemplateVersionId() { return templateVersionId; }
}
