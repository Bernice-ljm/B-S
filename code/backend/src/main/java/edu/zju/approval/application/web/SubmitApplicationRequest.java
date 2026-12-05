package edu.zju.approval.application.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record SubmitApplicationRequest(@PositiveOrZero int expectedDraftVersion,
                                       @NotBlank @Size(max = 80) String idempotencyKey) { }
