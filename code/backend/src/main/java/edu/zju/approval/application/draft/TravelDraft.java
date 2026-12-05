package edu.zju.approval.application.draft;

import java.util.List;

public record TravelDraft(TravelDetails details,
                          List<TravelCompanion> companions,
                          List<AttachmentBinding> attachments) implements DraftContent {
    public TravelDraft {
        companions = List.copyOf(companions);
        attachments = List.copyOf(attachments);
    }
}
