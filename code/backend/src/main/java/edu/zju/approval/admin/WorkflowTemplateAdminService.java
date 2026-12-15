package edu.zju.approval.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.draft.DepartmentScope;
import edu.zju.approval.application.draft.TemplateFieldType;
import edu.zju.approval.workflow.definition.ApplicantDepartmentDutyRule;
import edu.zju.approval.workflow.definition.ApproverRuleJsonParser;
import edu.zju.approval.workflow.definition.DirectUserRule;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static edu.zju.approval.admin.AdminManagementException.Reason.*;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class WorkflowTemplateAdminService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final WorkflowTemplateDefinitionValidator validator;
    private final ApproverRuleJsonParser approvers;

    public WorkflowTemplateAdminService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
        this.validator = new WorkflowTemplateDefinitionValidator(json);
        this.approvers = new ApproverRuleJsonParser(json);
    }

    @Transactional(readOnly = true)
    public AdminModels.PageView<TemplateView> list(long actorId, String status, String keyword, int page, int size) {
        verifyAdmin(actorId);
        if (page < 0 || size < 1 || size > 100 || (status != null && !List.of("DRAFT", "PUBLISHED", "DISABLED").contains(status)))
            throw fail(INVALID_QUERY, "Template query is invalid");
        String where = " WHERE 1=1";
        var args = new ArrayList<Object>();
        if (status != null) { where += " AND t.status=?"; args.add(status); }
        if (keyword != null && !keyword.isBlank()) {
            where += " AND (t.template_key LIKE ? OR t.name LIKE ?)";
            args.add("%" + keyword.trim() + "%"); args.add("%" + keyword.trim() + "%");
        }
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM workflow_templates t" + where, Long.class, args.toArray());
        args.add(size); args.add((long) page * size);
        var ids = jdbc.queryForList("SELECT t.id FROM workflow_templates t" + where
                + " ORDER BY t.updated_at DESC,t.id DESC LIMIT ? OFFSET ?", Long.class, args.toArray());
        return new AdminModels.PageView<>(ids.stream().map(this::view).toList(), page, size, total);
    }

    @Transactional(readOnly = true)
    public TemplateView get(long actorId, long templateId) {
        verifyAdmin(actorId);
        return view(templateId);
    }

    @Transactional(readOnly = true)
    public List<AdminModels.DepartmentView> departments(long actorId) {
        verifyAdmin(actorId);
        return jdbc.query("SELECT id,department_code,name,status FROM departments ORDER BY name,id",
                (rs,n)->new AdminModels.DepartmentView(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4)));
    }

    @Transactional
    public TemplateView create(long actorId, WorkflowTemplateDefinitionRequest request) {
        lockAdmin(actorId);
        validateIdentity(request);
        validateDepartmentInputs(request);
        var idem = claim(actorId, "TPL_CREATE", request.idempotencyKey(), 0,
                hash("create|" + normalizedPayload(request)));
        if (idem.replay) return replay(idem, TemplateView.class);
        String key = "CUSTOM_" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
        long templateId = insertId("INSERT INTO workflow_templates(template_key,name,description,status,created_by) VALUES(?,?,?,'DRAFT',?)",
                key, request.name().trim(), blankToNull(request.description()), actorId);
        long versionId = insertId("INSERT INTO workflow_template_versions(template_id,version_no,status,department_scope,published_at,created_by) VALUES(?,1,'DRAFT',?,NULL,?)",
                templateId, validator.scope(request.departmentScope()).name(), actorId);
        replaceDefinition(versionId, request);
        jdbc.update("UPDATE idempotency_records SET resource_id=? WHERE id=?", templateId, idem.id);
        audit(actorId, "WORKFLOW_TEMPLATE_CREATED", templateId, null,
                map("templateKey", key, "status", "DRAFT"), request.idempotencyKey(), idem.id);
        var result = view(templateId);
        complete(idem.id, result);
        return result;
    }

    @Transactional
    public TemplateView saveDraft(long actorId, long templateId, long versionId,
                                  WorkflowTemplateDefinitionRequest request) {
        lockAdmin(actorId);
        validateIdentity(request);
        validateDepartmentInputs(request);
        lockTemplate(templateId);
        var version = lockVersion(templateId, versionId);
        if (!"DRAFT".equals(version.status)) throw fail(WORKFLOW_TEMPLATE_STATE_CONFLICT, "Only a draft version can be edited");
        var idem = claim(actorId, "TPL_UPDATE", request.idempotencyKey(), templateId,
                hash("update|" + templateId + "|" + versionId + "|" + normalizedPayload(request)));
        if (idem.replay) return replay(idem, TemplateView.class);
        var before = definition(versionId);
        String currentHash = fingerprint(before);
        if (request.expectedDefinitionHash() == null || !currentHash.equals(request.expectedDefinitionHash()))
            throw fail(WORKFLOW_TEMPLATE_VERSION_CONFLICT, "Draft changed since it was loaded; reload before saving");
        var template = templateRow(templateId);
        if (!"DRAFT".equals(template.status) && !template.name.equals(request.name().trim()))
            throw fail(WORKFLOW_TEMPLATE_STATE_CONFLICT, "Template name is immutable after its first published version");
        if ("DRAFT".equals(template.status)) {
            jdbc.update("UPDATE workflow_templates SET name=?,description=? WHERE id=?",
                    request.name().trim(), blankToNull(request.description()), templateId);
        }
        jdbc.update("UPDATE workflow_template_versions SET department_scope=? WHERE id=? AND status='DRAFT'",
                validator.scope(request.departmentScope()).name(), versionId);
        replaceDefinition(versionId, request);
        audit(actorId, "WORKFLOW_TEMPLATE_DRAFT_SAVED", templateId,
                map("definitionHash", currentHash), map("definitionHash", fingerprint(definition(versionId))),
                request.idempotencyKey(), idem.id);
        var result = view(templateId);
        complete(idem.id, result);
        return result;
    }

    @Transactional
    public TemplateView newVersion(long actorId, long templateId, String key) {
        lockAdmin(actorId);
        lockTemplate(templateId);
        var template = templateRow(templateId);
        Long latest = jdbc.query("SELECT id FROM workflow_template_versions WHERE template_id=? AND status='PUBLISHED' ORDER BY version_no DESC LIMIT 1",
                (rs, n) -> rs.getLong(1), templateId).stream().findFirst().orElse(null);
        if (latest == null) throw fail(WORKFLOW_TEMPLATE_STATE_CONFLICT, "Publish the first version by editing its draft");
        var idem = claim(actorId, "TPL_NEW_VERSION", key, templateId, hash("new-version|" + templateId));
        if (idem.replay) return replay(idem, TemplateView.class);
        if (jdbc.queryForObject("SELECT COUNT(*) FROM workflow_template_versions WHERE template_id=? AND status='DRAFT'", Integer.class, templateId) > 0)
            throw fail(WORKFLOW_TEMPLATE_STATE_CONFLICT, "A draft version already exists");
        var source = lockVersion(templateId, latest);
        long nextNo = jdbc.queryForObject("SELECT COALESCE(MAX(version_no),0)+1 FROM workflow_template_versions WHERE template_id=?", Long.class, templateId);
        long newId = insertId("INSERT INTO workflow_template_versions(template_id,version_no,status,department_scope,published_at,created_by) VALUES(?,?,'DRAFT',?,NULL,?)",
                templateId, nextNo, source.scope, actorId);
        jdbc.update("INSERT INTO template_fields(template_version_id,field_key,label,data_type,required,validation_rule,sequence_no) "
                + "SELECT ?,field_key,label,data_type,required,validation_rule,sequence_no FROM template_fields WHERE template_version_id=? ORDER BY sequence_no,id", newId, latest);
        jdbc.update("INSERT INTO template_nodes(template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule,condition_rule) "
                + "SELECT ?,sequence_no,node_name,approval_mode,duty_key,assignee_rule,condition_rule FROM template_nodes WHERE template_version_id=? ORDER BY sequence_no,id", newId, latest);
        jdbc.update("INSERT INTO workflow_template_version_departments(template_version_id,department_id,scope_type) "
                + "SELECT ?,department_id,scope_type FROM workflow_template_version_departments WHERE template_version_id=? ORDER BY department_id", newId, latest);
        audit(actorId, "WORKFLOW_TEMPLATE_VERSION_CREATED", templateId,
                map("versionId", latest, "versionNo", source.versionNo),
                map("versionId", newId, "versionNo", nextNo, "status", "DRAFT"), key, idem.id);
        var result = view(templateId); complete(idem.id, result); return result;
    }

    @Transactional
    public TemplateView publish(long actorId, long templateId, long versionId, String key) {
        lockAdmin(actorId);
        lockTemplate(templateId);
        var version = lockVersion(templateId, versionId);
        var idem = claim(actorId, "TPL_PUBLISH", key, templateId, hash("publish|" + templateId + "|" + versionId));
        if (idem.replay) return replay(idem, TemplateView.class);
        if (!"DRAFT".equals(version.status)) throw fail(WORKFLOW_TEMPLATE_STATE_CONFLICT, "Only a draft version can be published");
        var definition = definition(versionId);
        var request = definition.asRequest("publish-validation", "publish-validation");
        validator.validatePublish(request);
        validateDepartmentRows(versionId, request);
        validateApprovers(request.nodes(), request.departmentScope(), request.departmentIds());
        jdbc.update("UPDATE workflow_template_versions SET status='PUBLISHED',published_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='DRAFT'", versionId);
        jdbc.update("UPDATE workflow_templates SET status='PUBLISHED' WHERE id=?", templateId);
        audit(actorId, "WORKFLOW_TEMPLATE_VERSION_PUBLISHED", templateId,
                map("versionId", versionId, "status", "DRAFT"), map("versionId", versionId, "status", "PUBLISHED"), key, idem.id);
        var result = view(templateId); complete(idem.id, result); return result;
    }

    @Transactional
    public TemplateView setEnabled(long actorId, long templateId, boolean enabled, String key) {
        lockAdmin(actorId);
        lockTemplate(templateId);
        var template = templateRow(templateId);
        String target = enabled ? "PUBLISHED" : "DISABLED";
        String operation = enabled ? "TPL_ENABLE" : "TPL_DISABLE";
        var idem = claim(actorId, operation, key, templateId, hash(operation + "|" + templateId));
        if (idem.replay) return replay(idem, TemplateView.class);
        boolean hasPublished = jdbc.queryForObject("SELECT COUNT(*) FROM workflow_template_versions WHERE template_id=? AND status='PUBLISHED'", Integer.class, templateId) > 0;
        if (!hasPublished || (!enabled && !"PUBLISHED".equals(template.status)) || (enabled && !"DISABLED".equals(template.status)))
            throw fail(WORKFLOW_TEMPLATE_STATE_CONFLICT, "Template state cannot be changed from " + template.status);
        jdbc.update("UPDATE workflow_templates SET status=? WHERE id=?", target, templateId);
        audit(actorId, enabled ? "WORKFLOW_TEMPLATE_ENABLED" : "WORKFLOW_TEMPLATE_DISABLED", templateId,
                map("status", template.status), map("status", target), key, idem.id);
        var result = view(templateId); complete(idem.id, result); return result;
    }

    private void validateDepartmentRows(long versionId, WorkflowTemplateDefinitionRequest request) {
        var ids = request.departmentIds() == null ? List.<Long>of() : request.departmentIds();
        if (ids.isEmpty()) return;
        String marks = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        var active = jdbc.queryForList("SELECT id FROM departments WHERE status='ACTIVE' AND id IN (" + marks + ") ORDER BY id", Long.class, ids.toArray());
        if (active.size() != ids.size()) throw fail(WORKFLOW_TEMPLATE_INVALID, "Selected departments must exist and be active");
        jdbc.update("DELETE FROM workflow_template_version_departments WHERE template_version_id=?", versionId);
        for (Long id : ids) jdbc.update("INSERT INTO workflow_template_version_departments(template_version_id,department_id,scope_type) VALUES(?,?,'SELECTED_DEPARTMENTS')", versionId, id);
    }

    private void validateDepartmentInputs(WorkflowTemplateDefinitionRequest request) {
        var ids = request.departmentIds() == null ? List.<Long>of() : request.departmentIds();
        if (ids.stream().anyMatch(id -> id == null || id <= 0) || new HashSet<>(ids).size() != ids.size())
            throw fail(WORKFLOW_TEMPLATE_INVALID,"departmentIds must contain distinct positive IDs");
        if (ids.isEmpty()) return;
        String marks=String.join(",",java.util.Collections.nCopies(ids.size(),"?"));
        var found=jdbc.queryForList("SELECT id FROM departments WHERE status='ACTIVE' AND id IN ("+marks+")",Long.class,ids.toArray());
        if(found.size()!=ids.size())throw fail(WORKFLOW_TEMPLATE_INVALID,"Selected departments must exist and be active");
        if (validator.scope(request.departmentScope()) == DepartmentScope.ALL_DEPARTMENTS)
            throw fail(WORKFLOW_TEMPLATE_INVALID,"ALL_DEPARTMENTS templates must not contain departmentIds");
    }

    private void validateApprovers(List<WorkflowTemplateDefinitionRequest.Node> nodes,
                                   String scope, List<Long> selectedDepartmentIds) {
        List<Long> applicableDepartments = validator.scope(scope) == DepartmentScope.ALL_DEPARTMENTS
                ? jdbc.queryForList("SELECT id FROM departments WHERE status='ACTIVE' ORDER BY id", Long.class)
                : (selectedDepartmentIds == null ? List.of() : selectedDepartmentIds);
        for (var node : nodes) {
            var rule = approvers.parse(node.assigneeRule(), node.dutyKey());
            if (rule instanceof DirectUserRule direct) {
                Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id=? AND status='ACTIVE'", Integer.class, direct.userId());
                if (count == null || count != 1) throw fail(WORKFLOW_TEMPLATE_INVALID, "Direct approver must be an active user");
            } else if (rule instanceof ApplicantDepartmentDutyRule duty) {
                for (Long departmentId : applicableDepartments) {
                    Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM position_assignments pa "
                            + "JOIN approval_positions p ON p.id=pa.position_id JOIN users u ON u.id=pa.user_id "
                            + "JOIN departments d ON d.id=p.department_id WHERE p.department_id=? AND p.duty_key=? "
                            + "AND p.status='ACTIVE' AND d.status='ACTIVE' AND u.status='ACTIVE' "
                            + "AND pa.assignment_type='PRIMARY' AND p.effective_from<=CURRENT_TIMESTAMP(3) "
                            + "AND (p.effective_to IS NULL OR p.effective_to>CURRENT_TIMESTAMP(3)) "
                            + "AND pa.assigned_at<=CURRENT_TIMESTAMP(3) AND (pa.ended_at IS NULL OR pa.ended_at>CURRENT_TIMESTAMP(3))",
                            Integer.class, departmentId, duty.dutyKey());
                    if (count == null || count != 1) throw fail(WORKFLOW_TEMPLATE_INVALID,
                            "Duty " + duty.dutyKey() + " must resolve to exactly one active primary approver in department " + departmentId);
                }
            }
        }
    }

    private void replaceDefinition(long versionId, WorkflowTemplateDefinitionRequest request) {
        validator.validateDraft(request);
        var fields = request.fields() == null ? List.<WorkflowTemplateDefinitionRequest.Field>of() : request.fields();
        var nodes = request.nodes() == null ? List.<WorkflowTemplateDefinitionRequest.Node>of() : request.nodes();
        jdbc.update("DELETE FROM workflow_template_version_departments WHERE template_version_id=?", versionId);
        jdbc.update("DELETE FROM template_nodes WHERE template_version_id=?", versionId);
        jdbc.update("DELETE FROM template_fields WHERE template_version_id=?", versionId);
        if ("SELECTED_DEPARTMENTS".equals(request.departmentScope())) {
            for (Long id : request.departmentIds() == null ? List.<Long>of() : request.departmentIds()) {
                jdbc.update("INSERT INTO workflow_template_version_departments(template_version_id,department_id,scope_type) VALUES(?,?,'SELECTED_DEPARTMENTS')", versionId, id);
            }
        }
        for (int i = 0; i < fields.size(); i++) {
            var field = fields.get(i);
            String type;
            try { type = TemplateFieldType.valueOf(field.dataType()).name(); }
            catch (RuntimeException ex) { throw fail(WORKFLOW_TEMPLATE_INVALID, "Unknown template field type"); }
            String rule = validator.json(field.validationRule(), "validationRule");
            jdbc.update("INSERT INTO template_fields(template_version_id,field_key,label,data_type,required,validation_rule,sequence_no) VALUES(?,?,?,?,?,CAST(? AS JSON),?)",
                    versionId, field.fieldKey().trim(), field.label().trim(), type, field.required(), rule, i + 1);
        }
        for (int i = 0; i < nodes.size(); i++) {
            var node = nodes.get(i);
            jdbc.update("INSERT INTO template_nodes(template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule,condition_rule) VALUES(?,?,?,?,?,CAST(? AS JSON),CAST(? AS JSON))",
                    versionId, i + 1, node.nodeName().trim(), node.approvalMode(), node.dutyKey().trim(), node.assigneeRule(), validator.json(node.conditionRule(), "conditionRule"));
        }
    }

    private TemplateView view(long id) {
        var t = templateRow(id);
        var versions = jdbc.query("SELECT id,version_no,status,department_scope,published_at,created_at FROM workflow_template_versions WHERE template_id=? ORDER BY version_no DESC",
                (rs, n) -> new VersionRow(rs.getLong("id"), rs.getInt("version_no"), rs.getString("status"), rs.getString("department_scope"), rs.getTimestamp("published_at") == null ? null : rs.getTimestamp("published_at").toLocalDateTime(), rs.getTimestamp("created_at").toLocalDateTime()), id);
        return new TemplateView(t.id, t.key, t.name, t.description, t.status, t.createdBy, t.createdAt, t.updatedAt,
                versions.stream().map(v -> versionView(v, definition(v.id))).toList());
    }

    private Definition definition(long versionId) {
        var version = jdbc.query("SELECT department_scope FROM workflow_template_versions WHERE id=?", (rs, n) -> rs.getString(1), versionId).stream().findFirst().orElse(null);
        if (version == null) throw fail(WORKFLOW_TEMPLATE_VERSION_NOT_FOUND, "Template version not found");
        var departments = jdbc.queryForList("SELECT department_id FROM workflow_template_version_departments WHERE template_version_id=? ORDER BY department_id", Long.class, versionId);
        var fields = jdbc.query("SELECT field_key,label,data_type,required,CAST(validation_rule AS CHAR CHARACTER SET utf8mb4) AS validation_rule FROM template_fields WHERE template_version_id=? ORDER BY sequence_no,id",
                (rs, n) -> new WorkflowTemplateDefinitionRequest.Field(rs.getString("field_key"), rs.getString("label"), rs.getString("data_type"), rs.getBoolean("required"), rs.getString("validation_rule")), versionId);
        var nodes = jdbc.query("SELECT node_name,approval_mode,duty_key,CAST(assignee_rule AS CHAR CHARACTER SET utf8mb4) AS assignee_rule,CAST(condition_rule AS CHAR CHARACTER SET utf8mb4) AS condition_rule FROM template_nodes WHERE template_version_id=? ORDER BY sequence_no,id",
                (rs, n) -> new WorkflowTemplateDefinitionRequest.Node(rs.getString("node_name"), rs.getString("approval_mode"), rs.getString("duty_key"), rs.getString("assignee_rule"), rs.getString("condition_rule")), versionId);
        return new Definition(version, departments, fields, nodes);
    }

    private VersionView versionView(VersionRow row, Definition definition) {
        return new VersionView(row.id, row.versionNo, row.status, row.scope, row.publishedAt, row.createdAt,
                definition.departments, definition.fields, definition.nodes, fingerprint(definition));
    }

    private String fingerprint(Definition definition) {
        try { return sha256(json.writeValueAsString(definition)); }
        catch (Exception ex) { throw fail(PERSISTENCE_CONFLICT, "Unable to fingerprint template draft"); }
    }

    private TemplateRow templateRow(long id) {
        return jdbc.query("SELECT id,template_key,name,description,status,created_by,created_at,updated_at FROM workflow_templates WHERE id=?",
                (rs, n) -> new TemplateRow(rs.getLong("id"), rs.getString("template_key"), rs.getString("name"), rs.getString("description"), rs.getString("status"), rs.getLong("created_by"), rs.getTimestamp("created_at").toLocalDateTime(), rs.getTimestamp("updated_at").toLocalDateTime()), id)
                .stream().findFirst().orElseThrow(() -> fail(WORKFLOW_TEMPLATE_NOT_FOUND, "Workflow template not found"));
    }

    private VersionRow lockVersion(long templateId, long versionId) {
        return jdbc.query("SELECT id,version_no,status,department_scope,published_at,created_at FROM workflow_template_versions WHERE id=? AND template_id=? FOR UPDATE",
                (rs, n) -> new VersionRow(rs.getLong("id"), rs.getInt("version_no"), rs.getString("status"), rs.getString("department_scope"), rs.getTimestamp("published_at") == null ? null : rs.getTimestamp("published_at").toLocalDateTime(), rs.getTimestamp("created_at").toLocalDateTime()), versionId, templateId)
                .stream().findFirst().orElseThrow(() -> fail(WORKFLOW_TEMPLATE_VERSION_NOT_FOUND, "Workflow template version not found"));
    }

    private void lockTemplate(long id) { jdbc.query("SELECT id FROM workflow_templates WHERE id=? FOR UPDATE", (rs,n)->rs.getLong(1), id).stream().findFirst().orElseThrow(() -> fail(WORKFLOW_TEMPLATE_NOT_FOUND, "Workflow template not found")); }
    private void verifyAdmin(long actorId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM users u JOIN user_roles ur ON ur.user_id=u.id JOIN roles r ON r.id=ur.role_id WHERE u.id=? AND u.status='ACTIVE' AND r.role_key='SYSTEM_ADMIN' AND r.status='ACTIVE'", Integer.class, actorId);
        if (count == null || count != 1) throw fail(USER_STATE_CONFLICT, "Administrator authority changed");
    }
    private void lockAdmin(long actorId) {
        jdbc.query("SELECT id FROM roles WHERE role_key='SYSTEM_ADMIN' FOR UPDATE", (rs,n)->rs.getLong(1))
                .stream().findFirst().orElseThrow(() -> fail(USER_STATE_CONFLICT,"System administrator role is unavailable"));
        verifyAdmin(actorId);
    }
    private void validateIdentity(WorkflowTemplateDefinitionRequest request) {
        if (request == null) throw fail(WORKFLOW_TEMPLATE_INVALID, "Template definition is required");
        if (request.name() == null || request.name().isBlank() || request.name().length() > 120) throw fail(WORKFLOW_TEMPLATE_INVALID, "Template name is required");
        validator.scope(request.departmentScope());
    }

    private Idem claim(long actor, String operation, String key, long resource, String requestHash) {
        var rows = jdbc.query("SELECT id,request_hash,status,saved_result FROM idempotency_records WHERE actor_id=? AND operation=? AND idempotency_key=? FOR UPDATE",
                (rs,n)->new Idem(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),true),actor,operation,key);
        if (!rows.isEmpty()) {
            var old=rows.getFirst();
            if (!old.hash.equals(requestHash)) throw fail(IDEMPOTENCY_CONFLICT,"Idempotency key is bound to another template command");
            if (!"SUCCEEDED".equals(old.status) || old.result == null) throw fail(IDEMPOTENCY_IN_PROGRESS,"Template command is already in progress");
            return old;
        }
        jdbc.update("INSERT INTO idempotency_records(actor_id,operation,idempotency_key,resource_id,draft_version,request_hash,status) VALUES(?,?,?, ?,NULL,?,'PROCESSING')",actor,operation,key,resource,requestHash);
        long id=jdbc.queryForObject("SELECT id FROM idempotency_records WHERE actor_id=? AND operation=? AND idempotency_key=?",Long.class,actor,operation,key);
        return new Idem(id,requestHash,"PROCESSING",null,false);
    }
    private <T>T replay(Idem idem,Class<T> type){try{return json.readValue(idem.result,type);}catch(Exception ex){throw fail(PERSISTENCE_CONFLICT,"Saved template command result is invalid");}}
    private void complete(long id,Object result){try{jdbc.update("UPDATE idempotency_records SET status='SUCCEEDED',saved_result=?,completed_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PROCESSING'",json.writeValueAsString(result),id);}catch(Exception ex){throw fail(PERSISTENCE_CONFLICT,"Unable to save template command result");}}
    private void audit(long actor,String action,long target,Map<String,Object> before,Map<String,Object> after,String key,long idem){audit(actor,action,target,before,after,key,idem,null);}
    private void audit(long actor,String action,long target,Map<String,Object> before,Map<String,Object> after,String key,long idem,String ignored){
        String operationId=UUID.randomUUID().toString();
        try{jdbc.update("INSERT INTO admin_audit_logs(actor_id,actor_kind,actor_label,operation_id,action,target_type,target_id,before_summary,after_summary,reason,idempotency_record_id,request_key) VALUES(?,'USER',NULL,?,?,'WORKFLOW_TEMPLATE',?,?,?,NULL,?,?)",actor,operationId,action,target,json.writeValueAsString(before),json.writeValueAsString(after),idem,key);}
        catch(Exception ex){throw fail(PERSISTENCE_CONFLICT,"Unable to persist workflow template audit event");}
    }
    private long insertId(String sql,Object... args){var key=new GeneratedKeyHolder();jdbc.update(connection->{var ps=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)ps.setObject(i+1,args[i]);return ps;},key);if(key.getKey()==null)throw fail(PERSISTENCE_CONFLICT,"Template insert did not return an identifier");return key.getKey().longValue();}
    private String normalizedPayload(Object value){try{return json.writeValueAsString(value);}catch(Exception ex){throw fail(WORKFLOW_TEMPLATE_INVALID,"Template request cannot be serialized");}}
    private static String blankToNull(String s){return s==null||s.isBlank()?null:s.trim();}
    private static String hash(String value){return sha256(value);}
    private static String sha256(String value){try{return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception ex){throw new IllegalStateException(ex);}}
    private static Map<String,Object> map(Object... pairs){var result=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)result.put((String)pairs[i],pairs[i+1]);return result;}
    private static AdminManagementException fail(AdminManagementException.Reason reason,String message){return new AdminManagementException(reason,message);}

    public record TemplateView(long id,String templateKey,String name,String description,String status,long createdBy,
                               LocalDateTime createdAt,LocalDateTime updatedAt,List<VersionView> versions) { }
    public record VersionView(long id,int versionNo,String status,String departmentScope,LocalDateTime publishedAt,
                              LocalDateTime createdAt,List<Long> departmentIds,
                              List<WorkflowTemplateDefinitionRequest.Field> fields,
                              List<WorkflowTemplateDefinitionRequest.Node> nodes,String definitionHash) { }
    private record TemplateRow(long id,String key,String name,String description,String status,long createdBy,LocalDateTime createdAt,LocalDateTime updatedAt) { }
    private record VersionRow(long id,int versionNo,String status,String scope,LocalDateTime publishedAt,LocalDateTime createdAt) { }
    private record Definition(String scope,List<Long> departments,List<WorkflowTemplateDefinitionRequest.Field> fields,List<WorkflowTemplateDefinitionRequest.Node> nodes) {
        WorkflowTemplateDefinitionRequest asRequest(String hash,String key){return new WorkflowTemplateDefinitionRequest("validation","",scope,departments,fields,nodes,hash,key);}
    }
    private record Idem(long id,String hash,String status,String result,boolean replay) { }
}
