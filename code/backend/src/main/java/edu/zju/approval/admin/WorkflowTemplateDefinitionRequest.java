package edu.zju.approval.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record WorkflowTemplateDefinitionRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 1000) String description,
        @NotBlank String departmentScope,
        @Size(max = 100) List<Long> departmentIds,
        @Size(max = 100) List<@Valid Field> fields,
        @Size(max = 50) List<@Valid Node> nodes,
        String expectedDefinitionHash,
        @NotBlank @Size(max = 80) String idempotencyKey) {

    public record Field(@NotBlank @Size(max = 64) String fieldKey,
                        @NotBlank @Size(max = 100) String label,
                        @NotBlank String dataType,
                        boolean required,
                        String validationRule) { }

    public record Node(@NotBlank @Size(max = 100) String nodeName,
                       @NotBlank String approvalMode,
                       @NotBlank @Size(max = 64) String dutyKey,
                       @NotBlank @Size(max = 65535) String assigneeRule,
                       @Size(max = 65535) String conditionRule) { }
}
