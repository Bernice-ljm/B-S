package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(
    name = "app.persistence.enabled",
    havingValue = "true",
    matchIfMissing = true
)
public class AdminDepartmentCommandService {

    private final AdminCommandSupport support;
    private final AdminDepartmentRepository departments;

    public AdminDepartmentCommandService(
        AdminCommandSupport support,
        AdminDepartmentRepository departments
    ) {
        this.support = support;
        this.departments = departments;
    }

    @Transactional
    public AdminModels.ManagedDepartmentView createDepartment(
        long actorId,
        String codeValue,
        String nameValue,
        Long parentId,
        String reason,
        String key
    ) {
        String code = support.departmentCode(codeValue);
        String name = support.departmentName(nameValue);
        support.lockRoles(List.of("SYSTEM_ADMIN"));
        support.lockUsers(actorId);
        support.verifyAdmin(actorId);
        AdminCommandJournal.Entry idem = support.claim(
            actorId,
            "DEPARTMENT_CREATE",
            key,
            parentId == null ? 0 : parentId,
            support.hash(
                "create-department|" +
                    code +
                    "|" +
                    name +
                    "|" +
                    parentId +
                    "|" +
                    support.normalized(reason)
            )
        );
        if (idem.replay()) return support.replay(
            idem,
            AdminModels.ManagedDepartmentView.class
        );
        if (parentId != null) {
            departments.lockAll(List.of(parentId));
            if (!"ACTIVE".equals(departments.findLocked(parentId).status())) {
                throw support.fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
            }
        }
        if (departments.codeExists(code, null)) {
            throw support.fail(DEPARTMENT_CODE_CONFLICT, "Department code already exists");
        }
        long departmentId = departments.create(code, name, parentId);
        String operationId = UUID.randomUUID().toString();
        support.audit(
            actorId,
            operationId,
            "DEPARTMENT_CREATED",
            "DEPARTMENT",
            departmentId,
            Map.of(),
            support.map(
                "departmentCode",
                code,
                "name",
                name,
                "parentId",
                parentId,
                "status",
                "ACTIVE"
            ),
            reason,
            idem.id(),
            key
        );
        var result = support.records.findDepartment(departmentId);
        support.complete(idem.id(), result);
        return result;
    }

    @Transactional
    public AdminModels.ManagedDepartmentView updateDepartment(
        long actorId,
        long departmentId,
        String codeValue,
        String nameValue,
        Long parentId,
        String reason,
        String key
    ) {
        String code = support.departmentCode(codeValue);
        String name = support.departmentName(nameValue);
        Long hintedParent = departments.parentHint(departmentId);
        support.lockRoles(List.of("SYSTEM_ADMIN"));
        support.lockUsers(actorId);
        support.verifyAdmin(actorId);
        AdminCommandJournal.Entry idem = support.claim(
            actorId,
            "DEPARTMENT_UPDATE",
            key,
            departmentId,
            support.hash(
                "update-department|" +
                    departmentId +
                    "|" +
                    code +
                    "|" +
                    name +
                    "|" +
                    parentId +
                    "|" +
                    support.normalized(reason)
            )
        );
        if (idem.replay()) return support.replay(
            idem,
            AdminModels.ManagedDepartmentView.class
        );
        List<Long> ids = new ArrayList<>();
        ids.add(departmentId);
        if (hintedParent != null) ids.add(hintedParent);
        if (parentId != null) ids.add(parentId);
        departments.lockAll(ids);
        var current = departments.findLocked(departmentId);
        if (!java.util.Objects.equals(current.parentId(), hintedParent)) {
            throw support.fail(
                DEPARTMENT_HIERARCHY_CONFLICT,
                "Department parent changed concurrently"
            );
        }
        if (parentId != null) {
            if (parentId == departmentId) throw support.fail(
                DEPARTMENT_HIERARCHY_CONFLICT,
                "Department cannot be its own parent"
            );
            if (!"ACTIVE".equals(departments.findLocked(parentId).status())) {
                throw support.fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
            }
            if (departments.wouldCreateCycle(departmentId, parentId)) {
                throw support.fail(
                    DEPARTMENT_HIERARCHY_CONFLICT,
                    "Department hierarchy would contain a cycle"
                );
            }
        }
        if (departments.codeExists(code, departmentId)) {
            throw support.fail(DEPARTMENT_CODE_CONFLICT, "Department code already exists");
        }
        departments.update(departmentId, code, name, parentId);
        String operationId = UUID.randomUUID().toString();
        support.audit(
            actorId,
            operationId,
            "DEPARTMENT_UPDATED",
            "DEPARTMENT",
            departmentId,
            support.map(
                "departmentCode",
                current.code(),
                "name",
                current.name(),
                "parentId",
                current.parentId(),
                "status",
                current.status()
            ),
            support.map(
                "departmentCode",
                code,
                "name",
                name,
                "parentId",
                parentId,
                "status",
                current.status()
            ),
            reason,
            idem.id(),
            key
        );
        var result = support.records.findDepartment(departmentId);
        support.complete(idem.id(), result);
        return result;
    }

    @Transactional
    public AdminModels.ManagedDepartmentView setDepartmentEnabled(
        long actorId,
        long departmentId,
        boolean enabled,
        String reason,
        String key
    ) {
        Long hintedParent = departments.parentHint(departmentId);
        support.lockRoles(List.of("SYSTEM_ADMIN"));
        support.lockUsers(actorId);
        support.verifyAdmin(actorId);
        String operation = enabled ? "DEPARTMENT_ENABLE" : "DEPARTMENT_DISABLE";
        AdminCommandJournal.Entry idem = support.claim(
            actorId,
            operation,
            key,
            departmentId,
            support.hash(operation + "|" + departmentId + "|" + support.normalized(reason))
        );
        if (idem.replay()) return support.replay(
            idem,
            AdminModels.ManagedDepartmentView.class
        );
        List<Long> ids = new ArrayList<>();
        ids.add(departmentId);
        if (hintedParent != null) ids.add(hintedParent);
        departments.lockAll(ids);
        var current = departments.findLocked(departmentId);
        if (!java.util.Objects.equals(current.parentId(), hintedParent)) {
            throw support.fail(
                DEPARTMENT_HIERARCHY_CONFLICT,
                "Department parent changed concurrently"
            );
        }
        String expected = enabled ? "DISABLED" : "ACTIVE";
        String target = enabled ? "ACTIVE" : "DISABLED";
        if (!expected.equals(current.status())) {
            throw support.fail(
                DEPARTMENT_STATE_CONFLICT,
                "Department state does not allow this operation"
            );
        }
        if (enabled && current.parentId() != null) {
            if (!"ACTIVE".equals(departments.findLocked(current.parentId()).status())) {
                throw support.fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
            }
        }
        if (!enabled) departments.verifyCanBeDisabled(departmentId);
        departments.changeStatus(departmentId, expected, target);
        String operationId = UUID.randomUUID().toString();
        support.audit(
            actorId,
            operationId,
            enabled ? "DEPARTMENT_ENABLED" : "DEPARTMENT_DISABLED",
            "DEPARTMENT",
            departmentId,
            support.map("status", expected),
            support.map("status", target),
            reason,
            idem.id(),
            key
        );
        var result = support.records.findDepartment(departmentId);
        support.complete(idem.id(), result);
        return result;
    }
}

