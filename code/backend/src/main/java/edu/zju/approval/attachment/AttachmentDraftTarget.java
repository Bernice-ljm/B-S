package edu.zju.approval.attachment;

import edu.zju.approval.application.domain.ApplicationStatus;

public record AttachmentDraftTarget(long id, long applicantId, ApplicationStatus status,
                                    String applicationType, Long templateVersionId) { }
