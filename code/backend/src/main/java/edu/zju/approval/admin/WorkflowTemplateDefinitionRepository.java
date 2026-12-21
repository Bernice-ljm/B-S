package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.WORKFLOW_TEMPLATE_VERSION_NOT_FOUND;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

final class WorkflowTemplateDefinitionRepository {

  private final JdbcTemplate jdbc;

  WorkflowTemplateDefinitionRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  void replace(
    long versionId,
    String departmentScope,
    List<Long> departmentIds,
    List<StoredField> fields,
    List<StoredNode> nodes
  ) {
    jdbc.update(
      "DELETE FROM workflow_template_version_departments WHERE template_version_id=?",
      versionId
    );
    jdbc.update(
      "DELETE FROM template_nodes WHERE template_version_id=?",
      versionId
    );
    jdbc.update(
      "DELETE FROM template_fields WHERE template_version_id=?",
      versionId
    );
    if ("SELECTED_DEPARTMENTS".equals(departmentScope)) {
      for (Long departmentId : departmentIds) {
        jdbc.update(
          "INSERT INTO workflow_template_version_departments(" +
            "template_version_id,department_id,scope_type) " +
            "VALUES(?,?,'SELECTED_DEPARTMENTS')",
          versionId,
          departmentId
        );
      }
    }
    for (int index = 0; index < fields.size(); index++) {
      StoredField field = fields.get(index);
      jdbc.update(
        "INSERT INTO template_fields(" +
          "template_version_id,field_key,label,data_type,required," +
          "validation_rule,sequence_no) VALUES(?,?,?,?,?,CAST(? AS JSON),?)",
        versionId,
        field.fieldKey(),
        field.label(),
        field.dataType(),
        field.required(),
        field.validationRule(),
        index + 1
      );
    }
    for (int index = 0; index < nodes.size(); index++) {
      StoredNode node = nodes.get(index);
      jdbc.update(
        "INSERT INTO template_nodes(" +
          "template_version_id,sequence_no,node_name,approval_mode,duty_key," +
          "assignee_rule,condition_rule) " +
          "VALUES(?,?,?,?,?,CAST(? AS JSON),CAST(? AS JSON))",
        versionId,
        index + 1,
        node.nodeName(),
        node.approvalMode(),
        node.dutyKey(),
        node.assigneeRule(),
        node.conditionRule()
      );
    }
  }

  Definition find(long versionId) {
    String scope = jdbc
      .query(
        "SELECT department_scope FROM workflow_template_versions WHERE id=?",
        (rs, row) -> rs.getString(1),
        versionId
      )
      .stream()
      .findFirst()
      .orElse(null);
    if (scope == null) throw new AdminManagementException(
      WORKFLOW_TEMPLATE_VERSION_NOT_FOUND,
      "Template version not found"
    );
    var departments = jdbc.queryForList(
      "SELECT department_id FROM workflow_template_version_departments " +
        "WHERE template_version_id=? ORDER BY department_id",
      Long.class,
      versionId
    );
    var fields = jdbc.query(
      "SELECT field_key,label,data_type,required," +
        "CAST(validation_rule AS CHAR CHARACTER SET utf8mb4) AS validation_rule " +
        "FROM template_fields WHERE template_version_id=? ORDER BY sequence_no,id",
      (rs, row) ->
        new WorkflowTemplateDefinitionRequest.Field(
          rs.getString("field_key"),
          rs.getString("label"),
          rs.getString("data_type"),
          rs.getBoolean("required"),
          rs.getString("validation_rule")
        ),
      versionId
    );
    var nodes = jdbc.query(
      "SELECT node_name,approval_mode,duty_key," +
        "CAST(assignee_rule AS CHAR CHARACTER SET utf8mb4) AS assignee_rule," +
        "CAST(condition_rule AS CHAR CHARACTER SET utf8mb4) AS condition_rule " +
        "FROM template_nodes WHERE template_version_id=? ORDER BY sequence_no,id",
      (rs, row) ->
        new WorkflowTemplateDefinitionRequest.Node(
          rs.getString("node_name"),
          rs.getString("approval_mode"),
          rs.getString("duty_key"),
          rs.getString("assignee_rule"),
          rs.getString("condition_rule")
        ),
      versionId
    );
    return new Definition(scope, departments, fields, nodes);
  }

  record StoredField(
    String fieldKey,
    String label,
    String dataType,
    boolean required,
    String validationRule
  ) {}

  record StoredNode(
    String nodeName,
    String approvalMode,
    String dutyKey,
    String assigneeRule,
    String conditionRule
  ) {}

  record Definition(
    String scope,
    List<Long> departments,
    List<WorkflowTemplateDefinitionRequest.Field> fields,
    List<WorkflowTemplateDefinitionRequest.Node> nodes
  ) {
    WorkflowTemplateDefinitionRequest asRequest(String hash, String key) {
      return new WorkflowTemplateDefinitionRequest(
        "validation",
        "",
        scope,
        departments,
        fields,
        nodes,
        hash,
        key
      );
    }
  }
}
