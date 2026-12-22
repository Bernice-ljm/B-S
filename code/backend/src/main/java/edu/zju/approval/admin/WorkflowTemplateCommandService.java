package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(
    name = "app.persistence.enabled",
    havingValue = "true",
    matchIfMissing = true
)
public class WorkflowTemplateCommandService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final WorkflowTemplateDefinitionValidator validator;
    private final WorkflowTemplateCommandJournal commandJournal;
    private final WorkflowTemplateAuthorization authorization;
    private final WorkflowTemplateDefinitionRepository definitions;
    private final WorkflowTemplateViewReader views;
    private final WorkflowTemplateDefinitionService definitionService;

    public WorkflowTemplateCommandService(
        JdbcTemplate jdbc,
        ObjectMapper json,
        WorkflowTemplateDefinitionValidator validator,
        WorkflowTemplateCommandJournal commandJournal,
        WorkflowTemplateAuthorization authorization,
        WorkflowTemplateDefinitionRepository definitions,
        WorkflowTemplateViewReader views,
        WorkflowTemplateDefinitionService definitionService
    ) {
        this.jdbc = jdbc;
        this.json = json;
        this.validator = validator;
        this.commandJournal = commandJournal;
        this.authorization = authorization;
        this.definitions = definitions;
        this.views = views;
        this.definitionService = definitionService;
    }

    @Transactional
    public TemplateView create(
        long actorId,
        WorkflowTemplateDefinitionRequest request
    ) {
        authorization.lockAdmin(actorId);
        validateIdentity(request);
        definitionService.validateDepartmentInputs(request);
        var idem = claim(
            actorId,
            "TPL_CREATE",
            request.idempotencyKey(),
            0,
            hash("create|" + normalizedPayload(request))
        );
        if (idem.replay) return replay(idem, TemplateView.class);
        String key =
            "CUSTOM_" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
        long templateId = insertId(
            "INSERT INTO workflow_templates(template_key,name,description,status,created_by) VALUES(?,?,?,'DRAFT',?)",
            key,
            request.name().trim(),
            blankToNull(request.description()),
            actorId
        );
        long versionId = insertId(
            "INSERT INTO workflow_template_versions(template_id,version_no,status,department_scope,published_at,created_by) VALUES(?,1,'DRAFT',?,NULL,?)",
            templateId,
            validator.scope(request.departmentScope()).name(),
            actorId
        );
        definitionService.replace(versionId, request);
        jdbc.update(
            "UPDATE idempotency_records SET resource_id=? WHERE id=?",
            templateId,
            idem.id
        );
        audit(
            actorId,
            "WORKFLOW_TEMPLATE_CREATED",
            templateId,
            null,
            map("templateKey", key, "status", "DRAFT"),
            request.idempotencyKey(),
            idem.id
        );
        var result = views.find(templateId);
        complete(idem.id, result);
        return result;
    }

    @Transactional
    public TemplateView saveDraft(
        long actorId,
        long templateId,
        long versionId,
        WorkflowTemplateDefinitionRequest request
    ) {
        authorization.lockAdmin(actorId);
        validateIdentity(request);
        definitionService.validateDepartmentInputs(request);
        lockTemplate(templateId);
        var version = lockVersion(templateId, versionId);
        if (!"DRAFT".equals(version.status)) throw fail(
            WORKFLOW_TEMPLATE_STATE_CONFLICT,
            "Only a draft version can be edited"
        );
        var idem = claim(
            actorId,
            "TPL_UPDATE",
            request.idempotencyKey(),
            templateId,
            hash(
                "update|" +
                    templateId +
                    "|" +
                    versionId +
                    "|" +
                    normalizedPayload(request)
            )
        );
        if (idem.replay) return replay(idem, TemplateView.class);
        var before = definition(versionId);
        String currentHash = fingerprint(before);
        if (
            request.expectedDefinitionHash() == null ||
            !currentHash.equals(request.expectedDefinitionHash())
        ) throw fail(
            WORKFLOW_TEMPLATE_VERSION_CONFLICT,
            "Draft changed since it was loaded; reload before saving"
        );
        var template = templateRow(templateId);
        if (
            !"DRAFT".equals(template.status) &&
            !template.name.equals(request.name().trim())
        ) throw fail(
            WORKFLOW_TEMPLATE_STATE_CONFLICT,
            "Template name is immutable after its first published version"
        );
        if ("DRAFT".equals(template.status)) {
            jdbc.update(
                "UPDATE workflow_templates SET name=?,description=? WHERE id=?",
                request.name().trim(),
                blankToNull(request.description()),
                templateId
            );
        }
        definitions.updateDraftScope(
            versionId,
            validator.scope(request.departmentScope()).name()
        );
        definitionService.replace(versionId, request);
        audit(
            actorId,
            "WORKFLOW_TEMPLATE_DRAFT_SAVED",
            templateId,
            map("definitionHash", currentHash),
            map("definitionHash", fingerprint(definition(versionId))),
            request.idempotencyKey(),
            idem.id
        );
        var result = views.find(templateId);
        complete(idem.id, result);
        return result;
    }

    @Transactional
    public TemplateView newVersion(long actorId, long templateId, String key) {
        authorization.lockAdmin(actorId);
        lockTemplate(templateId);
        var template = templateRow(templateId);
        Long latest = definitions.findLatestPublishedVersionId(templateId);
        if (latest == null) throw fail(
            WORKFLOW_TEMPLATE_STATE_CONFLICT,
            "Publish the first version by editing its draft"
        );
        var idem = claim(
            actorId,
            "TPL_NEW_VERSION",
            key,
            templateId,
            hash("new-version|" + templateId)
        );
        if (idem.replay) return replay(idem, TemplateView.class);
        if (definitions.hasDraftVersion(templateId)) throw fail(
            WORKFLOW_TEMPLATE_STATE_CONFLICT,
            "A draft version already exists"
        );
        var source = lockVersion(templateId, latest);
        long nextNo = definitions.nextVersionNumber(templateId);
        long newId = definitions.createDraftVersion(
            templateId,
            nextNo,
            source.scope,
            actorId
        );
        definitions.copyDefinition(latest, newId);
        audit(
            actorId,
            "WORKFLOW_TEMPLATE_VERSION_CREATED",
            templateId,
            map("versionId", latest, "versionNo", source.versionNo),
            map("versionId", newId, "versionNo", nextNo, "status", "DRAFT"),
            key,
            idem.id
        );
        var result = views.find(templateId);
        complete(idem.id, result);
        return result;
    }

    @Transactional
    public TemplateView publish(
        long actorId,
        long templateId,
        long versionId,
        String key
    ) {
        authorization.lockAdmin(actorId);
        lockTemplate(templateId);
        var version = lockVersion(templateId, versionId);
        var idem = claim(
            actorId,
            "TPL_PUBLISH",
            key,
            templateId,
            hash("publish|" + templateId + "|" + versionId)
        );
        if (idem.replay) return replay(idem, TemplateView.class);
        if (!"DRAFT".equals(version.status)) throw fail(
            WORKFLOW_TEMPLATE_STATE_CONFLICT,
            "Only a draft version can be published"
        );
        var definition = definition(versionId);
        var request = definition.asRequest(
            "publish-validation",
            "publish-validation"
        );
        definitionService.validateForPublish(versionId, request);
        definitions.publish(templateId, versionId);
        audit(
            actorId,
            "WORKFLOW_TEMPLATE_VERSION_PUBLISHED",
            templateId,
            map("versionId", versionId, "status", "DRAFT"),
            map("versionId", versionId, "status", "PUBLISHED"),
            key,
            idem.id
        );
        var result = views.find(templateId);
        complete(idem.id, result);
        return result;
    }

    @Transactional
    public TemplateView setEnabled(
        long actorId,
        long templateId,
        boolean enabled,
        String key
    ) {
        authorization.lockAdmin(actorId);
        lockTemplate(templateId);
        var template = templateRow(templateId);
        String target = enabled ? "PUBLISHED" : "DISABLED";
        String operation = enabled ? "TPL_ENABLE" : "TPL_DISABLE";
        var idem = claim(
            actorId,
            operation,
            key,
            templateId,
            hash(operation + "|" + templateId)
        );
        if (idem.replay) return replay(idem, TemplateView.class);
        boolean hasPublished =
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM workflow_template_versions WHERE template_id=? AND status='PUBLISHED'",
                Integer.class,
                templateId
            ) >
            0;
        if (
            !hasPublished ||
            (!enabled && !"PUBLISHED".equals(template.status)) ||
            (enabled && !"DISABLED".equals(template.status))
        ) throw fail(
            WORKFLOW_TEMPLATE_STATE_CONFLICT,
            "Template state cannot be changed from " + template.status
        );
        jdbc.update(
            "UPDATE workflow_templates SET status=? WHERE id=?",
            target,
            templateId
        );
        audit(
            actorId,
            enabled ? "WORKFLOW_TEMPLATE_ENABLED" : "WORKFLOW_TEMPLATE_DISABLED",
            templateId,
            map("status", template.status),
            map("status", target),
            key,
            idem.id
        );
        var result = views.find(templateId);
        complete(idem.id, result);
        return result;
    }

    private WorkflowTemplateDefinitionRepository.Definition definition(
        long versionId
    ) {
        return definitions.find(versionId);
    }

    private String fingerprint(
        WorkflowTemplateDefinitionRepository.Definition definition
    ) {
        try {
            return sha256(json.writeValueAsString(definition));
        } catch (Exception ex) {
            throw fail(PERSISTENCE_CONFLICT, "Unable to fingerprint template draft");
        }
    }

    private TemplateRow templateRow(long id) {
        return jdbc
            .query(
                "SELECT id,template_key,name,description,status,created_by,created_at,updated_at FROM workflow_templates WHERE id=?",
                (rs, n) ->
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
                id
            )
            .stream()
            .findFirst()
            .orElseThrow(() ->
                fail(WORKFLOW_TEMPLATE_NOT_FOUND, "Workflow template not found")
            );
    }

    private VersionRow lockVersion(long templateId, long versionId) {
        return jdbc
            .query(
                "SELECT id,version_no,status,department_scope,published_at,created_at FROM workflow_template_versions WHERE id=? AND template_id=? FOR UPDATE",
                (rs, n) ->
                    new VersionRow(
                        rs.getLong("id"),
                        rs.getInt("version_no"),
                        rs.getString("status"),
                        rs.getString("department_scope"),
                        rs.getTimestamp("published_at") == null
                            ? null
                            : rs.getTimestamp("published_at").toLocalDateTime(),
                        rs.getTimestamp("created_at").toLocalDateTime()
                    ),
                versionId,
                templateId
            )
            .stream()
            .findFirst()
            .orElseThrow(() ->
                fail(
                    WORKFLOW_TEMPLATE_VERSION_NOT_FOUND,
                    "Workflow template version not found"
                )
            );
    }

    private void lockTemplate(long id) {
        jdbc
            .query(
                "SELECT id FROM workflow_templates WHERE id=? FOR UPDATE",
                (rs, n) -> rs.getLong(1),
                id
            )
            .stream()
            .findFirst()
            .orElseThrow(() ->
                fail(WORKFLOW_TEMPLATE_NOT_FOUND, "Workflow template not found")
            );
    }

    private void validateIdentity(WorkflowTemplateDefinitionRequest request) {
        if (request == null) throw fail(
            WORKFLOW_TEMPLATE_INVALID,
            "Template definition is required"
        );
        if (
            request.name() == null ||
            request.name().isBlank() ||
            request.name().length() > 120
        ) throw fail(WORKFLOW_TEMPLATE_INVALID, "Template name is required");
        validator.scope(request.departmentScope());
    }

    private Idem claim(
        long actor,
        String operation,
        String key,
        long resource,
        String requestHash
    ) {
        WorkflowTemplateCommandJournal.Entry entry = commandJournal.claim(
            actor,
            operation,
            key,
            resource,
            requestHash
        );
        return new Idem(
            entry.id(),
            entry.hash(),
            entry.status(),
            entry.result(),
            entry.replay()
        );
    }

    private <T> T replay(Idem idem, Class<T> type) {
        return commandJournal.replay(
            new WorkflowTemplateCommandJournal.Entry(
                idem.id,
                idem.hash,
                idem.status,
                idem.result,
                idem.replay
            ),
            type
        );
    }

    private void complete(long id, Object result) {
        commandJournal.complete(id, result);
    }

    private void audit(
        long actor,
        String action,
        long target,
        Map<String, Object> before,
        Map<String, Object> after,
        String key,
        long idem
    ) {
        commandJournal.audit(actor, action, target, before, after, key, idem);
    }

    private long insertId(String sql, Object... args) {
        var key = new GeneratedKeyHolder();
        jdbc.update(
            connection -> {
                var ps = connection.prepareStatement(
                    sql,
                    Statement.RETURN_GENERATED_KEYS
                );
                for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
                return ps;
            },
            key
        );
        if (key.getKey() == null) throw fail(
            PERSISTENCE_CONFLICT,
            "Template insert did not return an identifier"
        );
        return key.getKey().longValue();
    }

    private String normalizedPayload(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception ex) {
            throw fail(
                WORKFLOW_TEMPLATE_INVALID,
                "Template request cannot be serialized"
            );
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String hash(String value) {
        return sha256(value);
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

    private static Map<String, Object> map(Object... pairs) {
        var result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) result.put(
            (String) pairs[i],
            pairs[i + 1]
        );
        return result;
    }

    private static AdminManagementException fail(
        AdminManagementException.Reason reason,
        String message
    ) {
        return new AdminManagementException(reason, message);
    }

    public record TemplateView(
        long id,
        String templateKey,
        String name,
        String description,
        String status,
        long createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<VersionView> versions
    ) {}

    public record VersionView(
        long id,
        int versionNo,
        String status,
        String departmentScope,
        LocalDateTime publishedAt,
        LocalDateTime createdAt,
        List<Long> departmentIds,
        List<WorkflowTemplateDefinitionRequest.Field> fields,
        List<WorkflowTemplateDefinitionRequest.Node> nodes,
        String definitionHash
    ) {}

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

    private record VersionRow(
        long id,
        int versionNo,
        String status,
        String scope,
        LocalDateTime publishedAt,
        LocalDateTime createdAt
    ) {}

    private record Idem(
        long id,
        String hash,
        String status,
        String result,
        boolean replay
    ) {}
}


