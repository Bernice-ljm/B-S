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

  public AdminDepartmentCommandService(AdminCommandSupport support) {
    this.support = support;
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
      support.lockDepartments(List.of(parentId));
      if (!"ACTIVE".equals(support.lockedDepartment(parentId).status())) {
        throw support.fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
      }
    }
    if (support.departmentCodeExists(code, null)) {
      throw support.fail(DEPARTMENT_CODE_CONFLICT, "Department code already exists");
    }
    if (
      support.jdbc.update(
        "INSERT INTO departments(department_code,name,parent_id,status) VALUES(?,?,?,'ACTIVE')",
        code,
        name,
        parentId
      ) !=
      1
    ) throw support.fail(PERSISTENCE_CONFLICT, "Department creation conflicted");
    long departmentId = support.jdbc.queryForObject(
      "SELECT id FROM departments WHERE department_code=?",
      Long.class,
      code
    );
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
    Long hintedParent = support.departmentParentHint(departmentId);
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
    support.lockDepartments(ids);
    var current = support.lockedDepartment(departmentId);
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
      if (!"ACTIVE".equals(support.lockedDepartment(parentId).status())) {
        throw support.fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
      }
      if (support.wouldCreateDepartmentCycle(departmentId, parentId)) {
        throw support.fail(
          DEPARTMENT_HIERARCHY_CONFLICT,
          "Department hierarchy would contain a cycle"
        );
      }
    }
    if (support.departmentCodeExists(code, departmentId)) {
      throw support.fail(DEPARTMENT_CODE_CONFLICT, "Department code already exists");
    }
    if (
      support.jdbc.update(
        "UPDATE departments SET department_code=?,name=?,parent_id=? WHERE id=?",
        code,
        name,
        parentId,
        departmentId
      ) !=
      1
    ) {
      throw support.fail(PERSISTENCE_CONFLICT, "Department update conflicted");
    }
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
    Long hintedParent = support.departmentParentHint(departmentId);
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
    support.lockDepartments(ids);
    var current = support.lockedDepartment(departmentId);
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
      if (!"ACTIVE".equals(support.lockedDepartment(current.parentId()).status())) {
        throw support.fail(DEPARTMENT_UNAVAILABLE, "Parent department is unavailable");
      }
    }
    if (!enabled) support.verifyDepartmentCanBeDisabled(departmentId);
    if (
      support.jdbc.update(
        "UPDATE departments SET status=? WHERE id=? AND status=?",
        target,
        departmentId,
        expected
      ) !=
      1
    ) {
      throw support.fail(PERSISTENCE_CONFLICT, "Department state changed concurrently");
    }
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

