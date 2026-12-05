package edu.zju.approval.workflow.action;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ActOnTaskRequest(@NotNull TaskAction action, String comment,
                               @NotBlank @Size(max = 80) String idempotencyKey) { }
