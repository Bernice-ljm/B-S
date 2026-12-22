package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.PERSISTENCE_CONFLICT;
import static edu.zju.approval.admin.AdminManagementException.Reason.WORKFLOW_TEMPLATE_NOT_FOUND;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
    name = "app.persistence.enabled",
    havingValue = "true",
    matchIfMissing = true
)
final class WorkflowTemplateViewReader {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final WorkflowTemplateDefinitionRepository definitions;

    WorkflowTemplateViewReader(
        JdbcTemplate jdbc,
        ObjectMapper json,
        WorkflowTemplateDefinitionRepository definitions
    ) {
        this.jdbc = jdbc;
        this.json = json;
        this.definitions = definitions;
    }

    WorkflowTemplateCommandService.TemplateView find(long templateId) {
        var template = jdbc
            .query(
                "SELECT id,template_key,name,description,status,created_by,created_at,updated_at " +
                    "FROM workflow_templates WHERE id=?",
                (rs, rowNumber) ->
                    new TemplateRow(
                        rs.getLong("id"),
                        rs.getString("template_key"),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getString("status"),
                        rs.getLong("created_by"),
                        rs.getTimestamp("created_at").toLocalDateTime(),
                        rs.getTimestamp("updated_at").toLocalDateTime()
                    ),
                templateId
            )
            .stream()
            .findFirst()
            .orElseThrow(() ->
                new AdminManagementException(
                    WORKFLOW_TEMPLATE_NOT_FOUND,
                    "Workflow template not found"
                )
            );
        var versions = jdbc.query(
            "SELECT id,version_no,status,department_scope,published_at,created_at " +
                "FROM workflow_template_versions WHERE template_id=? ORDER BY version_no DESC",
            (rs, rowNumber) -> {
                var definition = definitions.find(rs.getLong("id"));
                return new WorkflowTemplateCommandService.VersionView(
                    rs.getLong("id"),
                    rs.getInt("version_no"),
                    rs.getString("status"),
                    rs.getString("department_scope"),
                    rs.getTimestamp("published_at") == null
                        ? null
                        : rs.getTimestamp("published_at").toLocalDateTime(),
                    rs.getTimestamp("created_at").toLocalDateTime(),
                    definition.departments(),
                    definition.fields(),
                    definition.nodes(),
                    fingerprint(definition)
                );
            },
            templateId
        );
        return new WorkflowTemplateCommandService.TemplateView(
            template.id(),
            template.key(),
            template.name(),
            template.description(),
            template.status(),
            template.createdBy(),
            template.createdAt(),
            template.updatedAt(),
            versions
        );
    }

    private String fingerprint(
        WorkflowTemplateDefinitionRepository.Definition definition
    ) {
        try {
            return sha256(json.writeValueAsString(definition));
        } catch (Exception ex) {
            throw new AdminManagementException(
                PERSISTENCE_CONFLICT,
                "Unable to fingerprint template draft"
            );
        }
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    value.getBytes(StandardCharsets.UTF_8)
                )
            );
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private record TemplateRow(
        long id,
        String key,
        String name,
        String description,
        String status,
        long createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
    ) {}
}
