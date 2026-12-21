package edu.zju.approval.admin;

import edu.zju.approval.auth.RegistrationRoleOption;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public final class AdminModels {
    private AdminModels() { }

    public record DepartmentView(long id, String departmentCode, String name, String status) { }
    public record ManagedDepartmentView(long id, String departmentCode, String name,
                                        Long parentId, String parentName, String status,
                                        long assignedUserCount, long activeChildCount,
                                        LocalDateTime createdAt, LocalDateTime updatedAt) { }
    public record IdentityRequestSummary(long id, String requestType, String status,
                                         DepartmentView requestedDepartment, RegistrationRoleOption requestedRole,
                                         String reviewReason,
                                         LocalDateTime createdAt, Long reviewedBy,
                                         LocalDateTime reviewedAt) { }
    public record UserView(long userId, String username, String fullName, String email, String status,
                           DepartmentView formalDepartment, List<String> roleKeys,
                           LocalDateTime createdAt, LocalDateTime updatedAt,
                           IdentityRequestSummary recentIdentityRequest) { }
    public record ReviewView(long id, UserView user, String requestType, String status,
                             DepartmentView requestedDepartment, RegistrationRoleOption requestedRole,
                             String reviewReason,
                             LocalDateTime createdAt, Long reviewedBy, LocalDateTime reviewedAt) { }
    public record ReviewDepartmentGroup(Long departmentId, String departmentName, long pendingCount,
                                        boolean organizationWide) { }
    public record PageView<T>(List<T> items, int page, int size, long total) { }
    public record RoleView(String roleKey, String displayName, String status) { }
    public record AuditView(long id, String operationId, String actorKind, Long actorId,
                            String actorLabel, String action, String targetType, long targetId,
                            Map<String, Object> beforeSummary, Map<String, Object> afterSummary,
                            String reason, String requestKey, LocalDateTime createdAt) { }
}
