package edu.zju.approval.attachment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record ReceiptBindingRequest(@NotNull @Positive Long attachmentId,
                                    @NotNull @Positive Long expenseItemId,
                                    @Size(max = 128) String receiptNo) { }
