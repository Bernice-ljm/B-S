package edu.zju.approval.application.draft;

public interface ApplicationDraftRepository {
    ApplicationDraftAggregate getDraft(long applicationId);
}
