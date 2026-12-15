package edu.zju.approval.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app.acceptance-seed.enabled", havingValue = "true")
public class AcceptanceDataSeeder implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final String password;

    public AcceptanceDataSeeder(JdbcTemplate jdbc, PasswordEncoder passwordEncoder,
            @Value("${app.acceptance-seed.password:}") String password) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (password.length() < 12) {
            throw new IllegalStateException("Acceptance seed password must contain at least 12 characters");
        }
        jdbc.update("UPDATE users SET password_hash=? WHERE id IN (1,2,3,4,6)", passwordEncoder.encode(password));
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM workflow_templates WHERE template_key='ACCEPTANCE_TWO_NODE'", Integer.class);
        if (count != null && count == 0) {
            jdbc.update("INSERT INTO workflow_templates (template_key,name,status,created_by) VALUES ('ACCEPTANCE_TWO_NODE','验收双节点模板','PUBLISHED',1)");
            Long templateId = jdbc.queryForObject(
                    "SELECT id FROM workflow_templates WHERE template_key='ACCEPTANCE_TWO_NODE'", Long.class);
            jdbc.update("INSERT INTO workflow_template_versions (template_id,version_no,status,department_scope,published_at,created_by) VALUES (?,1,'DRAFT','ALL_DEPARTMENTS',NULL,1)", templateId);
            Long versionId = jdbc.queryForObject(
                    "SELECT id FROM workflow_template_versions WHERE template_id=? AND version_no=1", Long.class,
                    templateId);
            jdbc.update("INSERT INTO template_fields (template_version_id,field_key,label,data_type,required,sequence_no) VALUES (?,'purpose','用途','TEXT',TRUE,1)", versionId);
            jdbc.update("INSERT INTO template_nodes (template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule) VALUES (?,1,'部门负责人审批','SINGLE','DEPARTMENT_MANAGER',CAST(? AS JSON))",
                    versionId, "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}");
            jdbc.update("INSERT INTO template_nodes (template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule) VALUES (?,2,'财务指定审批','SINGLE','DIRECT_USER',CAST(? AS JSON))",
                    versionId, "{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":6}");
            jdbc.update("UPDATE workflow_template_versions SET status='PUBLISHED', "
                    + "published_at=CURRENT_TIMESTAMP(3) WHERE id=?", versionId);
        }
    }
}
