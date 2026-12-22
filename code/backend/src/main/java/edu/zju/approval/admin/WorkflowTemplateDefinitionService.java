package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.WORKFLOW_TEMPLATE_INVALID;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.draft.DepartmentScope;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.definition.ApproverRuleJsonParser;
import edu.zju.approval.workflow.definition.DirectUserRule;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(
    name = "app.persistence.enabled",
    havingValue = "true",
    matchIfMissing = true
)
final class WorkflowTemplateDefinitionService {

    private final JdbcTemplate jdbc;
    private final WorkflowTemplateDefinitionValidator validator;
    private final ApproverRuleJsonParser approvers;
    private final WorkflowTemplateDefinitionRepository definitions;

    WorkflowTemplateDefinitionService(
        JdbcTemplate jdbc,
        ObjectMapper json,
        WorkflowTemplateDefinitionValidator validator,
        WorkflowTemplateDefinitionRepository definitions
    ) {
        this.jdbc = jdbc;
        this.validator = validator;
        this.approvers = new ApproverRuleJsonParser(json);
        this.definitions = definitions;
    }

    void validateDepartmentInputs(WorkflowTemplateDefinitionRequest request) {
        var ids = request.departmentIds() == null
            ? List.<Long>of()
            : request.departmentIds();
        if (
            ids.stream().anyMatch(id -> id == null || id <= 0) ||
            new HashSet<>(ids).size() != ids.size()
        ) throw invalid("departmentIds must contain distinct positive IDs");
        if (ids.isEmpty()) return;
        String marks = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        var found = jdbc.queryForList(
            "SELECT id FROM departments WHERE status='ACTIVE' AND id IN (" + marks + ")",
            Long.class,
            ids.toArray()
        );
        if (found.size() != ids.size()) throw invalid(
            "Selected departments must exist and be active"
        );
        if (validator.scope(request.departmentScope()) == DepartmentScope.ALL_DEPARTMENTS) {
            throw invalid("ALL_DEPARTMENTS templates must not contain departmentIds");
        }
    }

    void validateForPublish(
        long versionId,
        WorkflowTemplateDefinitionRequest request
    ) {
        validator.validatePublish(request);
        validateDepartmentRows(versionId, request);
        validateApprovers(
            request.nodes(),
            request.departmentScope(),
            request.departmentIds()
        );
    }

    void replace(long versionId, WorkflowTemplateDefinitionRequest request) {
        validator.validateDraft(request);
        var fields = request.fields() == null
            ? List.<WorkflowTemplateDefinitionRequest.Field>of()
            : request.fields();
        var nodes = request.nodes() == null
            ? List.<WorkflowTemplateDefinitionRequest.Node>of()
            : request.nodes();
        var storedFields = new ArrayList<WorkflowTemplateDefinitionRepository.StoredField>();
        for (var field : fields) {
            String dataType;
            try {
                dataType = TemplateFieldType.valueOf(field.dataType()).name();
            } catch (RuntimeException ex) {
                throw invalid("Unknown template field type");
            }
            storedFields.add(
                new WorkflowTemplateDefinitionRepository.StoredField(
                    field.fieldKey().trim(),
                    field.label().trim(),
                    dataType,
                    field.required(),
                    validator.json(field.validationRule(), "validationRule")
                )
            );
        }
        var storedNodes = nodes
            .stream()
            .map(node ->
                new WorkflowTemplateDefinitionRepository.StoredNode(
                    node.nodeName().trim(),
                    node.approvalMode(),
                    node.dutyKey().trim(),
                    node.assigneeRule(),
                    validator.json(node.conditionRule(), "conditionRule")
                )
            )
            .toList();
        definitions.replace(
            versionId,
            request.departmentScope(),
            request.departmentIds() == null ? List.of() : request.departmentIds(),
            storedFields,
            storedNodes
        );
    }

    private void validateDepartmentRows(
        long versionId,
        WorkflowTemplateDefinitionRequest request
    ) {
        var ids = request.departmentIds() == null
            ? List.<Long>of()
            : request.departmentIds();
        if (ids.isEmpty()) return;
        String marks = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        var active = jdbc.queryForList(
            "SELECT id FROM departments WHERE status='ACTIVE' AND id IN (" + marks + ") ORDER BY id",
            Long.class,
            ids.toArray()
        );
        if (active.size() != ids.size()) throw invalid(
            "Selected departments must exist and be active"
        );
        jdbc.update(
            "DELETE FROM workflow_template_version_departments WHERE template_version_id=?",
            versionId
        );
        for (Long id : ids) {
            jdbc.update(
                "INSERT INTO workflow_template_version_departments(" +
                    "template_version_id,department_id,scope_type) " +
                    "VALUES(?,?,'SELECTED_DEPARTMENTS')",
                versionId,
                id
            );
        }
    }

    private void validateApprovers(
        List<WorkflowTemplateDefinitionRequest.Node> nodes,
        String scope,
        List<Long> selectedDepartmentIds
    ) {
        List<Long> departments = validator.scope(scope) == DepartmentScope.ALL_DEPARTMENTS
            ? jdbc.queryForList(
                    "SELECT id FROM departments WHERE status='ACTIVE' ORDER BY id",
                    Long.class
                )
            : (selectedDepartmentIds == null ? List.of() : selectedDepartmentIds);
        for (var node : nodes) {
            var rule = approvers.parse(node.assigneeRule(), node.dutyKey());
            if (rule instanceof DirectUserRule direct) {
                Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM users WHERE id=? AND status='ACTIVE'",
                    Integer.class,
                    direct.userId()
                );
                if (count == null || count != 1) throw invalid(
                    "Direct approver must be an active user"
                );
            } else if (rule instanceof ApplicantDepartmentDutyRule duty) {
                validateDutyApprovers(departments, duty.dutyKey());
            }
        }
    }

    private void validateDutyApprovers(List<Long> departments, String dutyKey) {
        if (departments.isEmpty()) {
            return;
        }
        String marks = String.join(
            ",",
            java.util.Collections.nCopies(departments.size(), "?")
        );
        var parameters = new ArrayList<Object>();
        parameters.add(dutyKey);
        parameters.addAll(departments);
        Map<Long, Integer> counts = jdbc.query(
            "SELECT p.department_id,COUNT(*) AS approver_count " +
                "FROM position_assignments pa " +
                "JOIN approval_positions p ON p.id=pa.position_id " +
                "JOIN users u ON u.id=pa.user_id " +
                "JOIN departments d ON d.id=p.department_id " +
                "WHERE p.duty_key=? AND p.department_id IN (" + marks + ") " +
                "AND p.status='ACTIVE' AND d.status='ACTIVE' AND u.status='ACTIVE' " +
                "AND pa.assignment_type='PRIMARY' " +
                "AND p.effective_from<=CURRENT_TIMESTAMP(3) " +
                "AND (p.effective_to IS NULL OR p.effective_to>CURRENT_TIMESTAMP(3)) " +
                "AND pa.assigned_at<=CURRENT_TIMESTAMP(3) " +
                "AND (pa.ended_at IS NULL OR pa.ended_at>CURRENT_TIMESTAMP(3)) " +
                "GROUP BY p.department_id",
            (rs, row) -> new DutyApproverCount(rs.getLong(1), rs.getInt(2)),
            parameters.toArray()
        ).stream().collect(Collectors.toMap(
            DutyApproverCount::departmentId,
            DutyApproverCount::count
        ));
        for (Long departmentId : departments) {
            if (counts.getOrDefault(departmentId, 0) != 1) {
                throw invalid(
                "Duty " + dutyKey +
                " must resolve to exactly one active primary approver in department " +
                departmentId
                );
            }
        }
    }

    private record DutyApproverCount(long departmentId, int count) {}

    private static AdminManagementException invalid(String message) {
        return new AdminManagementException(WORKFLOW_TEMPLATE_INVALID, message);
    }
}
