package edu.zju.approval.application.draft;

import edu.zju.approval.application.domain.Application;

import java.util.Objects;

public record ApplicationDraftAggregate(Application application, DraftContent content) {
    public ApplicationDraftAggregate {
        Objects.requireNonNull(application, "application");
        Objects.requireNonNull(content, "content");
    }
}
