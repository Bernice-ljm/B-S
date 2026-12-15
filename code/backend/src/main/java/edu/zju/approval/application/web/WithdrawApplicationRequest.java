package edu.zju.approval.application.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record WithdrawApplicationRequest(
        @PositiveOrZero int expectedApplicationVersion,
        @NotBlank @Size(max = 80) String idempotencyKey) { }
