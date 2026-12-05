package edu.zju.approval.application.draft;

import edu.zju.approval.application.domain.ApplicationStatus;

public final class ApplicationIsNotDraftException extends RuntimeException {
    public ApplicationIsNotDraftException(long applicationId, ApplicationStatus status) {
        super("Application " + applicationId + " is not a draft: " + status);
    }
}
