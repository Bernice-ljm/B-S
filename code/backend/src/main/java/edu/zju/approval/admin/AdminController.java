package edu.zju.approval.admin;

import edu.zju.approval.auth.CurrentUser;
import edu.zju.approval.config.SystemConfigurationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class AdminController {
    private final AdminManagementService service;
    private final WorkflowTemplateAdminService templates;
    private final SystemConfigurationService systemConfiguration;

    public AdminController(AdminManagementService service, WorkflowTemplateAdminService templates,
                           SystemConfigurationService systemConfiguration) {
        this.service = service;
        this.templates = templates;
        this.systemConfiguration = systemConfiguration;
    }

    @GetMapping("/workflow-templates")
    AdminModels.PageView<WorkflowTemplateAdminService.TemplateView> workflowTemplates(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return templates.list(actorId(), status, keyword, page, size);
    }

    @GetMapping("/workflow-template-options/departments")
    java.util.List<AdminModels.DepartmentView> workflowTemplateDepartments() {
        return templates.departments(actorId());
    }

    @GetMapping("/workflow-templates/{templateId}")
    WorkflowTemplateAdminService.TemplateView workflowTemplate(@PathVariable long templateId) {
        return templates.get(actorId(), templateId);
    }

    @PostMapping("/workflow-templates")
    @ResponseStatus(HttpStatus.CREATED)
    WorkflowTemplateAdminService.TemplateView createWorkflowTemplate(
            @Valid @RequestBody WorkflowTemplateDefinitionRequest request) {
        return templates.create(actorId(), request);
    }

    @PutMapping("/workflow-templates/{templateId}/versions/{versionId}")
    WorkflowTemplateAdminService.TemplateView saveWorkflowTemplateDraft(
            @PathVariable long templateId, @PathVariable long versionId,
            @Valid @RequestBody WorkflowTemplateDefinitionRequest request) {
        return templates.saveDraft(actorId(), templateId, versionId, request);
    }

    @PostMapping("/workflow-templates/{templateId}/versions")
    WorkflowTemplateAdminService.TemplateView createWorkflowTemplateVersion(
            @PathVariable long templateId, @Valid @RequestBody IdempotentCommand command) {
        return templates.newVersion(actorId(), templateId, command.idempotencyKey());
    }

    @PostMapping("/workflow-templates/{templateId}/versions/{versionId}/publish")
    WorkflowTemplateAdminService.TemplateView publishWorkflowTemplate(
            @PathVariable long templateId, @PathVariable long versionId,
            @Valid @RequestBody IdempotentCommand command) {
        return templates.publish(actorId(), templateId, versionId, command.idempotencyKey());
    }

    @PostMapping("/workflow-templates/{templateId}/disable")
    WorkflowTemplateAdminService.TemplateView disableWorkflowTemplate(
            @PathVariable long templateId, @Valid @RequestBody IdempotentCommand command) {
        return templates.setEnabled(actorId(), templateId, false, command.idempotencyKey());
    }

    @PostMapping("/workflow-templates/{templateId}/enable")
    WorkflowTemplateAdminService.TemplateView enableWorkflowTemplate(
            @PathVariable long templateId, @Valid @RequestBody IdempotentCommand command) {
        return templates.setEnabled(actorId(), templateId, true, command.idempotencyKey());
    }

    @GetMapping("/identity-reviews")
    AdminModels.PageView<AdminModels.ReviewView> reviews(
            @RequestParam(defaultValue = "PENDING") String status,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listReviews(actorId(), status, departmentId, keyword, page, size);
    }

    @GetMapping("/identity-reviews/groups")
    java.util.List<AdminModels.ReviewDepartmentGroup> reviewGroups() {
        return service.reviewGroups(actorId());
    }

    @GetMapping("/identity-reviews/{requestId}")
    AdminModels.ReviewView review(@PathVariable long requestId) { return service.review(actorId(), requestId); }

    @PostMapping("/identity-reviews/{requestId}/approve")
    AdminModels.ReviewView approve(@PathVariable long requestId, @Valid @RequestBody ReviewCommand command) {
        return service.approve(actorId(), requestId, command.reason(), command.idempotencyKey());
    }

    @PostMapping("/identity-reviews/{requestId}/reject")
    AdminModels.ReviewView reject(@PathVariable long requestId, @Valid @RequestBody RequiredCommand command) {
        return service.reject(actorId(), requestId, command.reason(), command.idempotencyKey());
    }

    @GetMapping("/users")
    AdminModels.PageView<AdminModels.UserView> users(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) String roleKey,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listUsers(status, departmentId, roleKey, keyword, page, size);
    }

    @GetMapping("/users/{userId}")
    AdminModels.UserView user(@PathVariable long userId) { return service.user(userId); }

    @GetMapping("/departments")
    AdminModels.PageView<AdminModels.ManagedDepartmentView> departments(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listDepartments(status, keyword, page, size);
    }

    @PostMapping("/departments")
    @ResponseStatus(HttpStatus.CREATED)
    AdminModels.ManagedDepartmentView createDepartment(@Valid @RequestBody DepartmentCommand command) {
        return service.createDepartment(actorId(), command.departmentCode(), command.name(), command.parentId(),
                command.reason(), command.idempotencyKey());
    }

    @PutMapping("/departments/{departmentId}")
    AdminModels.ManagedDepartmentView updateDepartment(
            @PathVariable long departmentId, @Valid @RequestBody DepartmentCommand command) {
        return service.updateDepartment(actorId(), departmentId, command.departmentCode(), command.name(),
                command.parentId(), command.reason(), command.idempotencyKey());
    }

    @PostMapping("/departments/{departmentId}/disable")
    AdminModels.ManagedDepartmentView disableDepartment(
            @PathVariable long departmentId, @Valid @RequestBody RequiredCommand command) {
        return service.setDepartmentEnabled(actorId(), departmentId, false,
                command.reason(), command.idempotencyKey());
    }

    @PostMapping("/departments/{departmentId}/enable")
    AdminModels.ManagedDepartmentView enableDepartment(
            @PathVariable long departmentId, @Valid @RequestBody RequiredCommand command) {
        return service.setDepartmentEnabled(actorId(), departmentId, true,
                command.reason(), command.idempotencyKey());
    }

    @PostMapping("/users/{userId}/disable")
    AdminModels.UserView disable(@PathVariable long userId, @Valid @RequestBody RequiredCommand command) {
        return service.disable(actorId(), userId, command.reason(), command.idempotencyKey());
    }

    @PostMapping("/users/{userId}/restore")
    AdminModels.UserView restore(@PathVariable long userId, @Valid @RequestBody RequiredCommand command) {
        return service.restore(actorId(), userId, command.reason(), command.idempotencyKey());
    }

    @GetMapping("/roles")
    java.util.List<AdminModels.RoleView> roles() { return service.roles(); }

    @PostMapping("/users/{userId}/role-grants")
    AdminModels.UserView grant(@PathVariable long userId, @Valid @RequestBody RoleCommand command) {
        return service.changeRole(actorId(), userId, command.roleKey(), command.reason(),
                command.idempotencyKey(), true);
    }

    @PostMapping("/users/{userId}/role-revocations")
    AdminModels.UserView revoke(@PathVariable long userId, @Valid @RequestBody RoleCommand command) {
        return service.changeRole(actorId(), userId, command.roleKey(), command.reason(),
                command.idempotencyKey(), false);
    }

    @GetMapping("/audit-logs")
    AdminModels.PageView<AdminModels.AuditView> audits(
            @RequestParam(required = false) String operationId,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) Long targetId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Long actorId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.audits(operationId, targetType, targetId, action, actorId, page, size);
    }

    @GetMapping("/system-configuration")
    SystemConfigurationService.Settings systemConfiguration() {
        return systemConfiguration.current();
    }

    @PutMapping("/system-configuration")
    SystemConfigurationService.Settings updateSystemConfiguration(
            @Valid @RequestBody SystemConfigurationCommand command) {
        return systemConfiguration.update(actorId(), new SystemConfigurationService.Settings(
                        command.organizationName(), command.registrationEnabled(),
                        command.maxAttachmentsPerApplication(), command.maxAttachmentsPerExpense(),
                        command.maxAttachmentTotalBytes()),
                command.reason(), command.idempotencyKey());
    }

    private static long actorId() { return CurrentUser.get().orElseThrow().userId(); }

    public record ReviewCommand(@Size(max = 440) String reason,
                                @NotBlank @Size(max = 80) String idempotencyKey) { }
    public record RequiredCommand(@NotBlank @Size(max = 440) String reason,
                                  @NotBlank @Size(max = 80) String idempotencyKey) { }
    public record RoleCommand(@NotBlank @Size(max = 64) String roleKey,
                              @NotBlank @Size(max = 1000) String reason,
                              @NotBlank @Size(max = 80) String idempotencyKey) { }
    public record IdempotentCommand(@NotBlank @Size(max = 80) String idempotencyKey) { }
    public record DepartmentCommand(@NotBlank @Size(max = 32) String departmentCode,
                                    @NotBlank @Size(max = 100) String name,
                                    Long parentId,
                                    @NotBlank @Size(max = 1000) String reason,
                                    @NotBlank @Size(max = 80) String idempotencyKey) { }
    public record SystemConfigurationCommand(
            @NotBlank @Size(max = 100) String organizationName,
            boolean registrationEnabled,
            @Min(1) @Max(100) int maxAttachmentsPerApplication,
            @Min(1) @Max(100) int maxAttachmentsPerExpense,
            @Min(10485760L) @Max(1073741824L) long maxAttachmentTotalBytes,
            @NotBlank @Size(max = 1000) String reason,
            @NotBlank @Size(max = 80) String idempotencyKey) { }
}
