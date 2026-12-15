package edu.zju.approval.admin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static edu.zju.approval.admin.AdminManagementException.Reason.*;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class AdminManagementService {
    private static final List<String> ACCOUNT_STATUSES = List.of("PENDING_CONFIRMATION", "ACTIVE", "DISABLED");
    private static final List<String> REVIEW_STATUSES = List.of("PENDING", "APPROVED", "REJECTED");
    static final String DEPARTMENT_SELECT =
            "SELECT d.id,d.department_code,d.name,d.parent_id,p.name,d.status,d.created_at,d.updated_at," +
            "(SELECT COUNT(*) FROM users u WHERE u.department_id=d.id)," +
            "(SELECT COUNT(*) FROM departments c WHERE c.parent_id=d.id AND c.status='ACTIVE') " +
            "FROM departments d LEFT JOIN departments p ON p.id=d.parent_id";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public AdminManagementService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public AdminModels.PageView<AdminModels.ReviewView> listReviews(String status, Long departmentId,
                                                                     String keyword, int page, int size) {
        page(page, size);
        if (!REVIEW_STATUSES.contains(status)) throw fail(INVALID_QUERY, "Invalid review status");
        String where = " WHERE mr.request_type='DEPARTMENT_JOIN' AND mr.status=?";
        List<Object> args = new ArrayList<>(List.of(status));
        if (departmentId != null) { where += " AND mr.requested_department_id=?"; args.add(departmentId); }
        if (keyword != null && !keyword.isBlank()) {
            where += " AND (u.username LIKE ? OR u.full_name LIKE ? OR u.email LIKE ?)";
            String q = "%" + keyword.trim() + "%"; args.add(q); args.add(q); args.add(q);
        }
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM membership_requests mr JOIN users u ON u.id=mr.user_id" + where,
                Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        var items = jdbc.query(reviewSelect() + where + " ORDER BY mr.created_at DESC,mr.id DESC LIMIT ? OFFSET ?",
                this::mapReview, args.toArray());
        return new AdminModels.PageView<>(items, page, size, total);
    }

    @Transactional(readOnly = true)
    public AdminModels.ReviewView review(long requestId) {
        return findReview(requestId, false);
    }

    @Transactional(readOnly = true)
    public AdminModels.PageView<AdminModels.UserView> listUsers(String status, Long departmentId, String roleKey,
                                                                String keyword, int page, int size) {
        page(page, size);
        if (status != null && !ACCOUNT_STATUSES.contains(status)) throw fail(INVALID_QUERY, "Invalid account status");
        String where = " WHERE 1=1";
        List<Object> args = new ArrayList<>();
        if (status != null) { where += " AND u.status=?"; args.add(status); }
        if (departmentId != null) { where += " AND u.department_id=?"; args.add(departmentId); }
        if (roleKey != null && !roleKey.isBlank()) {
            where += " AND EXISTS(SELECT 1 FROM user_roles x JOIN roles xr ON xr.id=x.role_id WHERE x.user_id=u.id AND xr.role_key=?)";
            args.add(roleKey);
        }
        if (keyword != null && !keyword.isBlank()) {
            where += " AND (u.username LIKE ? OR u.full_name LIKE ? OR u.email LIKE ?)";
            String q = "%" + keyword.trim() + "%"; args.add(q); args.add(q); args.add(q);
        }
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM users u" + where, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        var items = jdbc.query(userSelect() + where + " GROUP BY u.id,d.id ORDER BY u.id LIMIT ? OFFSET ?",
                this::mapUser, args.toArray());
        return new AdminModels.PageView<>(items, page, size, total);
    }

    @Transactional(readOnly = true)
    public AdminModels.UserView user(long userId) { return findUser(userId); }

    @Transactional(readOnly = true)
    public List<AdminModels.RoleView> roles() {
        return jdbc.query("SELECT role_key,display_name,status FROM roles ORDER BY role_key",
                (rs, n) -> new AdminModels.RoleView(rs.getString(1), rs.getString(2), rs.getString(3)));
    }

    @Transactional(readOnly = true)
    public AdminModels.PageView<AdminModels.ManagedDepartmentView> listDepartments(
            String status, String keyword, int page, int size) {
        page(page, size);
        if (status != null && !List.of("ACTIVE", "DISABLED").contains(status)) {
            throw fail(INVALID_QUERY, "Invalid department status");
        }
        String where = " WHERE 1=1";
        List<Object> args = new ArrayList<>();
        if (status != null) { where += " AND d.status=?"; args.add(status); }
        String normalizedKeyword = blankToNull(keyword);
        if (normalizedKeyword != null && normalizedKeyword.length() > 100) {
            throw fail(INVALID_QUERY, "Department keyword is too long");
        }
        if (normalizedKeyword != null) {
            where += " AND (d.department_code LIKE ? OR d.name LIKE ?)";
            String value = "%" + normalizedKeyword + "%";
            args.add(value); args.add(value);
        }
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM departments d" + where,
                Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        var items = jdbc.query(departmentSelect() + where + " ORDER BY d.name,d.id LIMIT ? OFFSET ?",
                this::mapDepartment, args.toArray());
        return new AdminModels.PageView<>(items, page, size, total);
    }

    @Transactional
    public AdminModels.ManagedDepartmentView createDepartment(long actorId, String codeValue, String nameValue,
                                                               Long parentId, String reason, String key) {
        String code = departmentCode(codeValue);
        String name = departmentName(nameValue);
        lockRoles(List.of("SYSTEM_ADMIN")); lockUsers(actorId); verifyAdmin(actorId);
        Idem idem = claim(actorId, "DEPARTMENT_CREATE", key, parentId == null ? 0 : parentId,
                hash("create-department|" + code + "|" + name + "|" + parentId + "|" + normalized(reason)));
        if (idem.replay()) return replay(idem, AdminModels.ManagedDepartmentView.class);
        if (parentId != null) {
            lockDepartments(List.of(parentId));
            if (!"ACTIVE".equals(lockedDepartment(parentId).status)) {
                throw fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
            }
        }
        if (departmentCodeExists(code, null)) {
            throw fail(DEPARTMENT_CODE_CONFLICT, "Department code already exists");
        }
        if (jdbc.update("INSERT INTO departments(department_code,name,parent_id,status) VALUES(?,?,?,'ACTIVE')",
                code, name, parentId) != 1) throw fail(PERSISTENCE_CONFLICT, "Department creation conflicted");
        long departmentId = jdbc.queryForObject("SELECT id FROM departments WHERE department_code=?", Long.class, code);
        String operationId = UUID.randomUUID().toString();
        audit(actorId, operationId, "DEPARTMENT_CREATED", "DEPARTMENT", departmentId, Map.of(),
                map("departmentCode", code, "name", name, "parentId", parentId, "status", "ACTIVE"),
                reason, idem.id, key);
        var result = findDepartment(departmentId); complete(idem.id, result); return result;
    }

    @Transactional
    public AdminModels.ManagedDepartmentView updateDepartment(long actorId, long departmentId,
                                                               String codeValue, String nameValue, Long parentId,
                                                               String reason, String key) {
        String code = departmentCode(codeValue);
        String name = departmentName(nameValue);
        Long hintedParent = departmentParentHint(departmentId);
        lockRoles(List.of("SYSTEM_ADMIN")); lockUsers(actorId); verifyAdmin(actorId);
        Idem idem = claim(actorId, "DEPARTMENT_UPDATE", key, departmentId,
                hash("update-department|" + departmentId + "|" + code + "|" + name + "|" + parentId
                        + "|" + normalized(reason)));
        if (idem.replay()) return replay(idem, AdminModels.ManagedDepartmentView.class);
        List<Long> ids = new ArrayList<>(); ids.add(departmentId);
        if (hintedParent != null) ids.add(hintedParent);
        if (parentId != null) ids.add(parentId);
        lockDepartments(ids);
        var current = lockedDepartment(departmentId);
        if (!java.util.Objects.equals(current.parentId, hintedParent)) {
            throw fail(DEPARTMENT_HIERARCHY_CONFLICT, "Department parent changed concurrently");
        }
        if (parentId != null) {
            if (parentId == departmentId) throw fail(DEPARTMENT_HIERARCHY_CONFLICT, "Department cannot be its own parent");
            if (!"ACTIVE".equals(lockedDepartment(parentId).status)) {
                throw fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
            }
            if (wouldCreateDepartmentCycle(departmentId, parentId)) {
                throw fail(DEPARTMENT_HIERARCHY_CONFLICT, "Department hierarchy would contain a cycle");
            }
        }
        if (departmentCodeExists(code, departmentId)) {
            throw fail(DEPARTMENT_CODE_CONFLICT, "Department code already exists");
        }
        if (jdbc.update("UPDATE departments SET department_code=?,name=?,parent_id=? WHERE id=?",
                code, name, parentId, departmentId) != 1) {
            throw fail(PERSISTENCE_CONFLICT, "Department update conflicted");
        }
        String operationId = UUID.randomUUID().toString();
        audit(actorId, operationId, "DEPARTMENT_UPDATED", "DEPARTMENT", departmentId,
                map("departmentCode", current.code, "name", current.name, "parentId", current.parentId,
                        "status", current.status),
                map("departmentCode", code, "name", name, "parentId", parentId, "status", current.status),
                reason, idem.id, key);
        var result = findDepartment(departmentId); complete(idem.id, result); return result;
    }

    @Transactional
    public AdminModels.ManagedDepartmentView setDepartmentEnabled(long actorId, long departmentId,
                                                                  boolean enabled, String reason, String key) {
        Long hintedParent = departmentParentHint(departmentId);
        lockRoles(List.of("SYSTEM_ADMIN")); lockUsers(actorId); verifyAdmin(actorId);
        String operation = enabled ? "DEPARTMENT_ENABLE" : "DEPARTMENT_DISABLE";
        Idem idem = claim(actorId, operation, key, departmentId,
                hash(operation + "|" + departmentId + "|" + normalized(reason)));
        if (idem.replay()) return replay(idem, AdminModels.ManagedDepartmentView.class);
        List<Long> ids = new ArrayList<>(); ids.add(departmentId);
        if (hintedParent != null) ids.add(hintedParent);
        lockDepartments(ids);
        var current = lockedDepartment(departmentId);
        if (!java.util.Objects.equals(current.parentId, hintedParent)) {
            throw fail(DEPARTMENT_HIERARCHY_CONFLICT, "Department parent changed concurrently");
        }
        String expected = enabled ? "DISABLED" : "ACTIVE";
        String target = enabled ? "ACTIVE" : "DISABLED";
        if (!expected.equals(current.status)) {
            throw fail(DEPARTMENT_STATE_CONFLICT, "Department state does not allow this operation");
        }
        if (enabled && current.parentId != null) {
            if (!"ACTIVE".equals(lockedDepartment(current.parentId).status)) {
                throw fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
            }
        }
        if (!enabled) verifyDepartmentCanBeDisabled(departmentId);
        if (jdbc.update("UPDATE departments SET status=? WHERE id=? AND status=?", target, departmentId, expected) != 1) {
            throw fail(PERSISTENCE_CONFLICT, "Department state changed concurrently");
        }
        String operationId = UUID.randomUUID().toString();
        audit(actorId, operationId, enabled ? "DEPARTMENT_ENABLED" : "DEPARTMENT_DISABLED",
                "DEPARTMENT", departmentId, map("status", expected), map("status", target),
                reason, idem.id, key);
        var result = findDepartment(departmentId); complete(idem.id, result); return result;
    }

    @Transactional
    public AdminModels.ReviewView approve(long actorId, long requestId, String reason, String key) {
        var hint = reviewHint(requestId);
        if (hint.userId == actorId) throw fail(SELF_IDENTITY_REVIEW_FORBIDDEN, "Administrators cannot review themselves");
        lockRoles(List.of("EMPLOYEE", "SYSTEM_ADMIN"));
        lockUsers(actorId, hint.userId);
        verifyAdmin(actorId);
        String hash = hash("approve|" + requestId + "|" + normalized(reason));
        Idem idem = claim(actorId, "IDENTITY_APPROVE", key, requestId, hash);
        if (idem.replay()) return replay(idem, AdminModels.ReviewView.class);
        lockDepartment(hint.departmentId);
        var locked = lockReview(requestId);
        lockUserRoles(hint.userId);
        if (!"PENDING".equals(locked.status)) throw fail(IDENTITY_REVIEW_ALREADY_PROCESSED, "Identity review is already processed");
        if (!"PENDING_CONFIRMATION".equals(locked.userStatus)) throw fail(IDENTITY_REVIEW_STATE_CONFLICT, "User state conflicts with review");
        if (!"ACTIVE".equals(locked.departmentStatus)) throw fail(DEPARTMENT_UNAVAILABLE, "Requested department is unavailable");
        ensureVersion(locked.authorizationVersion);
        int a = jdbc.update("UPDATE membership_requests SET status='APPROVED',reason=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PENDING'",
                blankToNull(reason), actorId, requestId);
        int u = jdbc.update("UPDATE users SET status='ACTIVE',department_id=?,authorization_version=authorization_version+1 WHERE id=? AND status='PENDING_CONFIRMATION' AND authorization_version<?",
                hint.departmentId, hint.userId, Long.MAX_VALUE);
        int r = jdbc.update("INSERT INTO user_roles(user_id,role_id,granted_by) SELECT ?,id,? FROM roles WHERE role_key='EMPLOYEE'",
                hint.userId, actorId);
        if (a != 1 || u != 1 || r != 1) throw fail(PERSISTENCE_CONFLICT, "Identity approval conflicted");
        String op = UUID.randomUUID().toString();
        audit(actorId, op, "MEMBERSHIP_APPROVED", "MEMBERSHIP_REQUEST", requestId,
                map("status", "PENDING"), map("status", "APPROVED"), reason, idem.id, key);
        audit(actorId, op, "DEPARTMENT_ASSIGNED", "USER", hint.userId,
                map("departmentId", null), map("departmentId", hint.departmentId), reason, idem.id, key);
        audit(actorId, op, "USER_ACTIVATED", "USER", hint.userId,
                map("status", "PENDING_CONFIRMATION"), map("status", "ACTIVE"), reason, idem.id, key);
        audit(actorId, op, "ROLE_GRANTED", "USER_ROLE", hint.userId,
                map("roleKey", null), map("roleKey", "EMPLOYEE", "authorizationVersion", locked.authorizationVersion + 1), reason, idem.id, key);
        var result = findReview(requestId, false);
        complete(idem.id, result);
        return result;
    }

    @Transactional
    public AdminModels.ReviewView reject(long actorId, long requestId, String reason, String key) {
        var hint = reviewHint(requestId);
        if (hint.userId == actorId) throw fail(SELF_IDENTITY_REVIEW_FORBIDDEN, "Administrators cannot review themselves");
        lockRoles(List.of("SYSTEM_ADMIN"));
        lockUsers(actorId, hint.userId);
        verifyAdmin(actorId);
        Idem idem = claim(actorId, "IDENTITY_REJECT", key, requestId,
                hash("reject|" + requestId + "|" + normalized(reason)));
        if (idem.replay()) return replay(idem, AdminModels.ReviewView.class);
        var locked = lockReview(requestId);
        if (!"PENDING".equals(locked.status)) throw fail(IDENTITY_REVIEW_ALREADY_PROCESSED, "Identity review is already processed");
        if (!"PENDING_CONFIRMATION".equals(locked.userStatus)) throw fail(IDENTITY_REVIEW_STATE_CONFLICT, "User state conflicts with review");
        if (jdbc.update("UPDATE membership_requests SET status='REJECTED',reason=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PENDING'",
                reason.trim(), actorId, requestId) != 1) throw fail(PERSISTENCE_CONFLICT, "Identity rejection conflicted");
        String op = UUID.randomUUID().toString();
        audit(actorId, op, "MEMBERSHIP_REJECTED", "MEMBERSHIP_REQUEST", requestId,
                map("status", "PENDING"), map("status", "REJECTED"), reason, idem.id, key);
        var result = findReview(requestId, false); complete(idem.id, result); return result;
    }

    @Transactional
    public AdminModels.UserView disable(long actorId, long userId, String reason, String key) {
        if (actorId == userId) throw fail(SELF_ACCOUNT_STATE_CHANGE_FORBIDDEN, "Administrators cannot disable themselves");
        lockRoles(List.of("SYSTEM_ADMIN")); lockUsers(actorId, userId); verifyAdmin(actorId);
        Idem idem = claim(actorId, "USER_DISABLE", key, userId, hash("disable|" + userId + "|" + normalized(reason)));
        if (idem.replay()) return replay(idem, AdminModels.UserView.class);
        var target = lockedUser(userId); lockUserRoles(userId);
        if (!"ACTIVE".equals(target.status)) throw fail(USER_STATE_CONFLICT, "Only active users can be disabled");
        boolean admin = hasRole(userId, "SYSTEM_ADMIN");
        if (admin && activeAdminCount() <= 1) throw fail(LAST_ACTIVE_ADMIN_REQUIRED, "The last active administrator cannot be removed");
        ensureVersion(target.version);
        String op = UUID.randomUUID().toString();
        if (admin) {
            jdbc.update("DELETE ur FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key='SYSTEM_ADMIN'", userId);
            audit(actorId, op, "ROLE_REVOKED", "USER_ROLE", userId, map("roleKey", "SYSTEM_ADMIN"),
                    map("roleKey", null, "authorizationVersion", target.version + 1), reason, idem.id, key);
        }
        int changed = jdbc.update("UPDATE users SET status='DISABLED',authorization_version=authorization_version+? WHERE id=? AND status='ACTIVE' AND authorization_version<?",
                admin ? 1 : 0, userId, Long.MAX_VALUE);
        if (changed != 1) throw fail(PERSISTENCE_CONFLICT, "User state changed concurrently");
        audit(actorId, op, "USER_DISABLED", "USER", userId, map("status", "ACTIVE"), map("status", "DISABLED"), reason, idem.id, key);
        var result = findUser(userId); complete(idem.id, result); return result;
    }

    @Transactional
    public AdminModels.UserView restore(long actorId, long userId, String reason, String key) {
        if (actorId == userId) throw fail(SELF_ACCOUNT_STATE_CHANGE_FORBIDDEN, "Administrators cannot restore themselves");
        lockRoles(List.of("SYSTEM_ADMIN")); lockUsers(actorId, userId); verifyAdmin(actorId);
        Idem idem = claim(actorId, "USER_RESTORE", key, userId, hash("restore|" + userId + "|" + normalized(reason)));
        if (idem.replay()) return replay(idem, AdminModels.UserView.class);
        var target = lockedUser(userId);
        if (!"DISABLED".equals(target.status)) throw fail(USER_STATE_CONFLICT, "Only disabled users can be restored");
        if (target.departmentId == null || !activeDepartment(target.departmentId))
            throw fail(FORMAL_DEPARTMENT_UNAVAILABLE, "Formal department is unavailable");
        lockUserRoles(userId);
        if (!hasRole(userId, "EMPLOYEE")) throw fail(BASE_ROLE_REQUIRED, "Employee role is required");
        if (jdbc.update("UPDATE users SET status='ACTIVE' WHERE id=? AND status='DISABLED'", userId) != 1)
            throw fail(PERSISTENCE_CONFLICT, "User state changed concurrently");
        String op = UUID.randomUUID().toString();
        audit(actorId, op, "USER_RESTORED", "USER", userId, map("status", "DISABLED"), map("status", "ACTIVE"), reason, idem.id, key);
        var result = findUser(userId); complete(idem.id, result); return result;
    }

    @Transactional
    public AdminModels.UserView changeRole(long actorId, long userId, String roleKey, String reason, String key, boolean grant) {
        if (actorId == userId) throw fail(SELF_ROLE_CHANGE_FORBIDDEN, "Administrators cannot change their own roles");
        String normalizedRole = roleKey.trim().toUpperCase();
        lockRoles(List.of("SYSTEM_ADMIN", normalizedRole)); lockUsers(actorId, userId); verifyAdmin(actorId);
        String operation = grant ? "ROLE_GRANT" : "ROLE_REVOKE";
        Idem idem = claim(actorId, operation, key, userId,
                hash(operation + "|" + userId + "|" + normalizedRole + "|" + normalized(reason)));
        if (idem.replay()) return replay(idem, AdminModels.UserView.class);
        var target = lockedUser(userId); lockUserRoles(userId);
        if (!"ACTIVE".equals(target.status)) throw fail(TARGET_USER_NOT_ACTIVE, "Target user must be active");
        var role = roleId(normalizedRole);
        if (!"ACTIVE".equals(role.status)) throw fail(ROLE_UNAVAILABLE, "Role is unavailable");
        boolean present = hasRole(userId, normalizedRole);
        if (grant && present) throw fail(ROLE_ALREADY_GRANTED, "Role is already granted");
        if (!grant && !present) throw fail(ROLE_NOT_GRANTED, "Role is not granted");
        if (!grant && "EMPLOYEE".equals(normalizedRole)) throw fail(BASE_ROLE_REQUIRED, "Employee role cannot be revoked");
        if (!grant && "SYSTEM_ADMIN".equals(normalizedRole) && activeAdminCount() <= 1)
            throw fail(LAST_ACTIVE_ADMIN_REQUIRED, "The last active administrator cannot be removed");
        ensureVersion(target.version);
        int changed = grant
                ? jdbc.update("INSERT INTO user_roles(user_id,role_id,granted_by) VALUES(?,?,?)", userId, role.id, actorId)
                : jdbc.update("DELETE FROM user_roles WHERE user_id=? AND role_id=?", userId, role.id);
        if (changed != 1 || jdbc.update("UPDATE users SET authorization_version=authorization_version+1 WHERE id=? AND authorization_version<?",
                userId, Long.MAX_VALUE) != 1) throw fail(PERSISTENCE_CONFLICT, "Role change conflicted");
        String op = UUID.randomUUID().toString();
        audit(actorId, op, grant ? "ROLE_GRANTED" : "ROLE_REVOKED", "USER_ROLE", userId,
                grant ? map("roleKey", null) : map("roleKey", normalizedRole),
                grant ? map("roleKey", normalizedRole, "authorizationVersion", target.version + 1)
                        : map("roleKey", null, "authorizationVersion", target.version + 1), reason, idem.id, key);
        var result = findUser(userId); complete(idem.id, result); return result;
    }

    @Transactional(readOnly = true)
    public AdminModels.PageView<AdminModels.AuditView> audits(String operationId, String targetType, Long targetId,
                                                              String action, Long actorId, int page, int size) {
        page(page, size); String where = " WHERE 1=1"; List<Object> args = new ArrayList<>();
        if (operationId != null && !operationId.isBlank()) { where += " AND operation_id=?"; args.add(operationId); }
        if (targetType != null && !targetType.isBlank()) { where += " AND target_type=?"; args.add(targetType); }
        if (targetId != null) { where += " AND target_id=?"; args.add(targetId); }
        if (action != null && !action.isBlank()) { where += " AND action=?"; args.add(action); }
        if (actorId != null) { where += " AND actor_id=?"; args.add(actorId); }
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs" + where, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        var items = jdbc.query("SELECT id,operation_id,actor_kind,actor_id,actor_label,action,target_type,target_id,before_summary,after_summary,reason,request_key,created_at FROM admin_audit_logs" + where + " ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",
                (rs, n) -> new AdminModels.AuditView(rs.getLong(1), rs.getString(2), rs.getString(3),
                        (Long) rs.getObject(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getLong(8),
                        jsonMap(rs.getString(9)), jsonMap(rs.getString(10)), rs.getString(11), rs.getString(12),
                        rs.getObject(13, LocalDateTime.class)), args.toArray());
        return new AdminModels.PageView<>(items, page, size, total);
    }

    private void page(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw fail(INVALID_QUERY, "Page or size is invalid");
    }

    private String departmentSelect() {
        return DEPARTMENT_SELECT;
    }

    private AdminModels.ManagedDepartmentView findDepartment(long id) {
        var rows = jdbc.query(departmentSelect() + " WHERE d.id=?", this::mapDepartment, id);
        if (rows.isEmpty()) throw fail(DEPARTMENT_NOT_FOUND, "Department not found");
        return rows.getFirst();
    }

    private AdminModels.ManagedDepartmentView mapDepartment(java.sql.ResultSet rs, int n)
            throws java.sql.SQLException {
        return new AdminModels.ManagedDepartmentView(rs.getLong(1), rs.getString(2), rs.getString(3),
                (Long) rs.getObject(4), rs.getString(5), rs.getString(6), rs.getLong(9), rs.getLong(10),
                rs.getObject(7, LocalDateTime.class), rs.getObject(8, LocalDateTime.class));
    }

    private String userSelect() {
        return "SELECT u.id,u.username,u.full_name,u.email,u.status,u.created_at,u.updated_at," +
                "d.id,d.department_code,d.name,d.status,GROUP_CONCAT(r.role_key ORDER BY r.role_key) roles " +
                "FROM users u LEFT JOIN departments d ON d.id=u.department_id LEFT JOIN user_roles ur ON ur.user_id=u.id LEFT JOIN roles r ON r.id=ur.role_id";
    }

    private AdminModels.UserView findUser(long id) {
        var rows = jdbc.query(userSelect() + " WHERE u.id=? GROUP BY u.id,d.id", this::mapUser, id);
        if (rows.isEmpty()) throw fail(USER_NOT_FOUND, "User not found");
        var user = rows.getFirst();
        return new AdminModels.UserView(user.userId(), user.username(), user.fullName(), user.email(), user.status(),
                user.formalDepartment(), user.roleKeys(), user.createdAt(), user.updatedAt(), recentIdentityRequest(id));
    }

    private AdminModels.UserView mapUser(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        Long departmentId = (Long) rs.getObject(8);
        var department = departmentId == null ? null : new AdminModels.DepartmentView(departmentId,
                rs.getString(9), rs.getString(10), rs.getString(11));
        String roles = rs.getString(12);
        return new AdminModels.UserView(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), department, roles == null ? List.of() : List.of(roles.split(",")),
                rs.getObject(6, LocalDateTime.class), rs.getObject(7, LocalDateTime.class), null);
    }

    private AdminModels.IdentityRequestSummary recentIdentityRequest(long userId) {
        var rows = jdbc.query("SELECT mr.id,mr.request_type,mr.status,mr.reason,mr.created_at,mr.reviewed_by,mr.reviewed_at," +
                        "d.id,d.department_code,d.name,d.status FROM membership_requests mr " +
                        "JOIN departments d ON d.id=mr.requested_department_id " +
                        "WHERE mr.user_id=? AND mr.request_type='DEPARTMENT_JOIN' ORDER BY mr.created_at DESC,mr.id DESC LIMIT 1",
                (rs, n) -> new AdminModels.IdentityRequestSummary(rs.getLong(1), rs.getString(2), rs.getString(3),
                        new AdminModels.DepartmentView(rs.getLong(8), rs.getString(9), rs.getString(10), rs.getString(11)),
                        rs.getString(4), rs.getObject(5, LocalDateTime.class), (Long) rs.getObject(6),
                        rs.getObject(7, LocalDateTime.class)), userId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private String reviewSelect() {
        return "SELECT mr.id,mr.request_type,mr.status,mr.reason,mr.created_at,mr.reviewed_by,mr.reviewed_at," +
                "u.id,u.username,u.full_name,u.email,u.status,u.created_at,u.updated_at," +
                "fd.id,fd.department_code,fd.name,fd.status,rd.id,rd.department_code,rd.name,rd.status," +
                "(SELECT GROUP_CONCAT(r.role_key ORDER BY r.role_key) FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=u.id) roles " +
                "FROM membership_requests mr JOIN users u ON u.id=mr.user_id LEFT JOIN departments fd ON fd.id=u.department_id JOIN departments rd ON rd.id=mr.requested_department_id";
    }

    private AdminModels.ReviewView findReview(long id, boolean locked) {
        var rows = jdbc.query(reviewSelect() + " WHERE mr.id=? AND mr.request_type='DEPARTMENT_JOIN'" + (locked ? " FOR UPDATE" : ""), this::mapReview, id);
        if (rows.isEmpty()) throw fail(IDENTITY_REVIEW_NOT_FOUND, "Identity review not found"); return rows.getFirst();
    }

    private AdminModels.ReviewView mapReview(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        Long formalId = (Long) rs.getObject(15);
        var formal = formalId == null ? null : new AdminModels.DepartmentView(formalId, rs.getString(16), rs.getString(17), rs.getString(18));
        String roleText = rs.getString(23);
        var user = new AdminModels.UserView(rs.getLong(8), rs.getString(9), rs.getString(10), rs.getString(11),
                rs.getString(12), formal, roleText == null ? List.of() : List.of(roleText.split(",")),
                rs.getObject(13, LocalDateTime.class), rs.getObject(14, LocalDateTime.class), null);
        var requested = new AdminModels.DepartmentView(rs.getLong(19), rs.getString(20), rs.getString(21), rs.getString(22));
        return new AdminModels.ReviewView(rs.getLong(1), user, rs.getString(2), rs.getString(3), requested,
                rs.getString(4), rs.getObject(5, LocalDateTime.class), (Long) rs.getObject(6), rs.getObject(7, LocalDateTime.class));
    }

    private ReviewHint reviewHint(long id) {
        var rows = jdbc.query("SELECT user_id,requested_department_id FROM membership_requests WHERE id=? AND request_type='DEPARTMENT_JOIN'",
                (rs, n) -> new ReviewHint(rs.getLong(1), rs.getLong(2)), id);
        if (rows.isEmpty()) throw fail(IDENTITY_REVIEW_NOT_FOUND, "Identity review not found"); return rows.getFirst();
    }

    private LockedReview lockReview(long id) {
        return jdbc.queryForObject("SELECT mr.status,u.status,d.status,u.authorization_version FROM membership_requests mr JOIN users u ON u.id=mr.user_id JOIN departments d ON d.id=mr.requested_department_id WHERE mr.id=? FOR UPDATE",
                (rs, n) -> new LockedReview(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)), id);
    }

    private void lockRoles(List<String> keys) {
        var sorted = keys.stream().distinct().sorted().toList();
        String marks = String.join(",", java.util.Collections.nCopies(sorted.size(), "?"));
        var found = jdbc.queryForList("SELECT role_key FROM roles WHERE role_key IN (" + marks + ") ORDER BY role_key FOR UPDATE", String.class, sorted.toArray());
        if (found.size() != sorted.size()) throw fail(ROLE_NOT_FOUND, "Role not found");
    }

    private void lockUsers(long... ids) {
        var sorted = java.util.Arrays.stream(ids).distinct().sorted().boxed().toList();
        String marks = String.join(",", java.util.Collections.nCopies(sorted.size(), "?"));
        var found = jdbc.queryForList("SELECT id FROM users WHERE id IN (" + marks + ") ORDER BY id FOR UPDATE", Long.class, sorted.toArray());
        if (found.size() != sorted.size()) throw fail(USER_NOT_FOUND, "User not found");
    }

    private void verifyAdmin(long actorId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM users u JOIN user_roles ur ON ur.user_id=u.id JOIN roles r ON r.id=ur.role_id WHERE u.id=? AND u.status='ACTIVE' AND r.role_key='SYSTEM_ADMIN' AND r.status='ACTIVE'", Integer.class, actorId);
        if (count == null || count != 1) throw fail(USER_STATE_CONFLICT, "Administrator authority changed");
    }

    private Idem claim(long actor, String operation, String key, long resource, String hash) {
        var existing = jdbc.query("SELECT id,request_hash,status,saved_result FROM idempotency_records WHERE actor_id=? AND operation=? AND idempotency_key=? FOR UPDATE",
                (rs, n) -> new Idem(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), true), actor, operation, key);
        if (!existing.isEmpty()) {
            var item = existing.getFirst();
            if (!item.hash.equals(hash)) throw fail(IDEMPOTENCY_CONFLICT, "Idempotency key is bound to another request");
            if (!"SUCCEEDED".equals(item.status)) throw fail(IDEMPOTENCY_IN_PROGRESS, "Command is already in progress");
            if (item.savedResult == null || item.savedResult.isBlank())
                throw fail(PERSISTENCE_CONFLICT, "Saved idempotency result is unavailable");
            return item;
        }
        jdbc.update("INSERT INTO idempotency_records(actor_id,operation,idempotency_key,resource_id,draft_version,request_hash,status) VALUES(?,?,?,?,NULL,?,'PROCESSING')",
                actor, operation, key, resource, hash);
        long id = jdbc.queryForObject("SELECT id FROM idempotency_records WHERE actor_id=? AND operation=? AND idempotency_key=?", Long.class, actor, operation, key);
        return new Idem(id, hash, "PROCESSING", null, false);
    }

    private <T> T replay(Idem idem, Class<T> type) {
        try { return json.readValue(idem.savedResult, type); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw fail(PERSISTENCE_CONFLICT, "Saved idempotency result is invalid");
        }
    }

    private void complete(long id, Object result) {
        try {
            if (jdbc.update("UPDATE idempotency_records SET status='SUCCEEDED',saved_result=?,completed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PROCESSING'",
                    json.writeValueAsString(result), id) != 1) throw fail(PERSISTENCE_CONFLICT, "Idempotency completion conflicted");
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw fail(PERSISTENCE_CONFLICT, "Unable to save command result"); }
    }

    private void audit(long actor, String operationId, String action, String targetType, long targetId,
                       Map<String, Object> before, Map<String, Object> after, String reason, long idem, String key) {
        try {
            jdbc.update("INSERT INTO admin_audit_logs(actor_id,actor_kind,actor_label,operation_id,action,target_type,target_id,before_summary,after_summary,reason,idempotency_record_id,request_key) VALUES(?,'USER',NULL,?,?,?,?,?,?,?,?,?)",
                    actor, operationId, action, targetType, targetId, json.writeValueAsString(before),
                    json.writeValueAsString(after), blankToNull(reason), idem, key);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw fail(PERSISTENCE_CONFLICT, "Unable to save audit event"); }
    }

    private void lockDepartment(long id) { jdbc.queryForObject("SELECT id FROM departments WHERE id=? FOR UPDATE", Long.class, id); }
    private void lockDepartments(List<Long> ids) {
        var sorted = ids.stream().distinct().sorted().toList();
        if (sorted.isEmpty()) return;
        String marks = String.join(",", java.util.Collections.nCopies(sorted.size(), "?"));
        var found = jdbc.queryForList("SELECT id FROM departments WHERE id IN (" + marks + ") ORDER BY id FOR UPDATE",
                Long.class, sorted.toArray());
        if (found.size() != sorted.size()) throw fail(DEPARTMENT_NOT_FOUND, "Department not found");
    }
    private Long departmentParentHint(long id) {
        var rows = jdbc.queryForList("SELECT parent_id FROM departments WHERE id=?", Long.class, id);
        if (rows.isEmpty()) throw fail(DEPARTMENT_NOT_FOUND, "Department not found");
        return rows.getFirst();
    }
    private LockedDepartment lockedDepartment(long id) {
        var rows = jdbc.query("SELECT department_code,name,parent_id,status FROM departments WHERE id=?",
                (rs, n) -> new LockedDepartment(rs.getString(1), rs.getString(2),
                        (Long) rs.getObject(3), rs.getString(4)), id);
        if (rows.isEmpty()) throw fail(DEPARTMENT_NOT_FOUND, "Department not found");
        return rows.getFirst();
    }
    private boolean departmentCodeExists(String code, Long excludedId) {
        if (excludedId == null) {
            return Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM departments WHERE department_code=?)", Boolean.class, code));
        }
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM departments WHERE department_code=? AND id<>?)",
                Boolean.class, code, excludedId));
    }
    private boolean wouldCreateDepartmentCycle(long departmentId, long parentId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                WITH RECURSIVE ancestors AS (
                    SELECT id,parent_id FROM departments WHERE id=?
                    UNION ALL
                    SELECT d.id,d.parent_id FROM departments d JOIN ancestors a ON d.id=a.parent_id
                )
                SELECT EXISTS(SELECT 1 FROM ancestors WHERE id=?)
                """, Boolean.class, parentId, departmentId));
    }
    private void verifyDepartmentCanBeDisabled(long id) {
        long users = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE department_id=?", Long.class, id);
        long children = jdbc.queryForObject(
                "SELECT COUNT(*) FROM departments WHERE parent_id=? AND status='ACTIVE'", Long.class, id);
        long pendingRequests = jdbc.queryForObject("""
                SELECT COUNT(*) FROM membership_requests
                 WHERE requested_department_id=? AND status='PENDING'
                """, Long.class, id);
        long activeDuties = jdbc.queryForObject("""
                SELECT COUNT(*) FROM approval_positions
                 WHERE department_id=? AND status='ACTIVE'
                   AND effective_from<=CURRENT_TIMESTAMP(3)
                   AND (effective_to IS NULL OR effective_to>CURRENT_TIMESTAMP(3))
                """, Long.class, id);
        if (users + children + pendingRequests + activeDuties > 0) {
            throw new AdminManagementException(DEPARTMENT_IN_USE,
                    "Department still has active references",
                    map("assignedUsers", users, "activeChildren", children,
                            "pendingMembershipRequests", pendingRequests, "activeApprovalDuties", activeDuties));
        }
    }
    private boolean activeDepartment(long id) { return Boolean.TRUE.equals(jdbc.queryForObject("SELECT status='ACTIVE' FROM departments WHERE id=? FOR UPDATE", Boolean.class, id)); }
    private void lockUserRoles(long id) { jdbc.queryForList("SELECT role_id FROM user_roles WHERE user_id=? ORDER BY user_id,role_id FOR UPDATE", Long.class, id); }
    private boolean hasRole(long id, String role) { return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key=?)", Boolean.class, id, role)); }
    private long activeAdminCount() { return jdbc.queryForObject("SELECT COUNT(*) FROM users u JOIN user_roles ur ON ur.user_id=u.id JOIN roles r ON r.id=ur.role_id WHERE u.status='ACTIVE' AND r.role_key='SYSTEM_ADMIN' AND r.status='ACTIVE'", Long.class); }
    private LockedUser lockedUser(long id) { return jdbc.queryForObject("SELECT status,department_id,authorization_version FROM users WHERE id=?", (rs,n)->new LockedUser(rs.getString(1),(Long)rs.getObject(2),rs.getLong(3)), id); }
    private Role roleId(String key) {
        var rows=jdbc.query("SELECT id,status FROM roles WHERE role_key=?",(rs,n)->new Role(rs.getLong(1),rs.getString(2)),key);
        if(rows.isEmpty()) throw fail(ROLE_NOT_FOUND,"Role not found"); return rows.getFirst();
    }
    private void ensureVersion(long v) { if (v == Long.MAX_VALUE) throw fail(AUTHORIZATION_VERSION_EXHAUSTED, "Authorization version is exhausted"); }
    private static String normalized(String value) { return value == null ? "" : value.trim(); }
    private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    static String departmentCode(String value) {
        String code = normalized(value).toUpperCase(java.util.Locale.ROOT);
        if (!code.matches("[A-Z][A-Z0-9_]{1,31}")) {
            throw fail(INVALID_QUERY, "Department code must contain 2-32 uppercase letters, digits, or underscores");
        }
        return code;
    }
    static String departmentName(String value) {
        String name = normalized(value);
        if (name.isEmpty() || name.length() > 100) throw fail(INVALID_QUERY, "Department name is invalid");
        return name;
    }
    private static AdminManagementException fail(AdminManagementException.Reason reason, String message) { return new AdminManagementException(reason, message); }
    private static String hash(String value) {
        try { return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static Map<String,Object> map(Object... values) {
        Map<String,Object> result=new LinkedHashMap<>(); for(int i=0;i<values.length;i+=2) result.put((String)values[i],values[i+1]); return result;
    }
    private Map<String,Object> jsonMap(String value) {
        if(value==null) return Map.of(); try{return json.readValue(value,new TypeReference<>(){});}catch(Exception e){return Map.of();}
    }

    private record ReviewHint(long userId,long departmentId) { }
    private record LockedReview(String status,String userStatus,String departmentStatus,long authorizationVersion) { }
    private record LockedUser(String status,Long departmentId,long version) { }
    private record LockedDepartment(String code, String name, Long parentId, String status) { }
    private record Role(long id,String status) { }
    private record Idem(long id, String hash, String status, String savedResult, boolean replay) { }
}
