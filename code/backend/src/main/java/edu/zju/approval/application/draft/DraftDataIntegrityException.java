package edu.zju.approval.application.draft;

public final class DraftDataIntegrityException extends IllegalStateException {
    public DraftDataIntegrityException(long applicationId, String detail) {
        super("Draft " + applicationId + " is inconsistent: " + detail);
    }
}
