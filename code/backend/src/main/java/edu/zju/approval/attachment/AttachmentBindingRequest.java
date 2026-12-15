package edu.zju.approval.attachment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record AttachmentBindingRequest(@NotNull @Positive Long attachmentId,
                                       @NotNull AttachmentPurpose purpose,
                                       @Positive Long quoteId,
                                       @Positive Long fieldId,
                                       @Positive Integer sequenceNo) {
    public AttachmentBindingRequest(Long attachmentId, AttachmentPurpose purpose, Long quoteId) {
        this(attachmentId, purpose, quoteId, null, null);
    }
    public enum AttachmentPurpose { APPLICATION, QUOTE, OTHER }
}
