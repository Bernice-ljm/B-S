package edu.zju.approval.application.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateCustomApplicationRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 2000) String remarks,
        @Positive long templateVersionId,
        @PositiveOrZero long totalAmountMinor,
        @NotNull List<@Valid FieldValue> fields) {
    public record FieldValue(@Positive long fieldId, @Size(max = 10000) String value,
                             @Size(max = 20) List<@Positive Long> attachmentIds) { }
}
