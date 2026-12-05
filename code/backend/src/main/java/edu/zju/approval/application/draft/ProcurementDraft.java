package edu.zju.approval.application.draft;

import java.util.List;

public record ProcurementDraft(ProcurementDetails details,
                               List<ProcurementItem> items,
                               List<ProcurementQuote> quotes,
                               List<AttachmentBinding> attachments) implements DraftContent {
    public ProcurementDraft {
        items = List.copyOf(items);
        quotes = List.copyOf(quotes);
        attachments = List.copyOf(attachments);
    }
}
