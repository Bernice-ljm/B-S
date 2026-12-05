package edu.zju.approval.application.draft;

public final class ApplicationDraftNotFoundException extends RuntimeException {
    public ApplicationDraftNotFoundException(long applicationId) {
        super("Application does not exist: " + applicationId);
    }
}
