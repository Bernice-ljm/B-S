package edu.zju.approval.config;

import java.sql.Timestamp;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("acceptance")
@ConditionalOnProperty(
    name = "app.acceptance-seed.enabled",
    havingValue = "true"
)
public class AcceptanceDataSeeder implements ApplicationRunner {

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final String password;
    private final AcceptanceWorkflowEvidenceSeeder workflowEvidenceSeeder;

    public AcceptanceDataSeeder(
        JdbcTemplate jdbc,
        PasswordEncoder passwordEncoder,
        AcceptanceWorkflowEvidenceSeeder workflowEvidenceSeeder,
        @Value("${app.acceptance-seed.password:}") String password
    ) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.workflowEvidenceSeeder = workflowEvidenceSeeder;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        jdbc.update(
            "UPDATE users SET password_hash=? WHERE id IN (1,2,3,4,5,6,7) OR username='root.approver'",
            passwordEncoder.encode(password)
        );
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM workflow_templates WHERE template_key='ACCEPTANCE_TWO_NODE'",
            Integer.class
        );
        if (count != null && count == 0) {
            jdbc.update(
                "INSERT INTO workflow_templates (template_key,name,status,created_by) VALUES ('ACCEPTANCE_TWO_NODE','楠屾敹鍙岃妭鐐规ā鏉?,'PUBLISHED',1)"
            );
            Long templateId = jdbc.queryForObject(
                "SELECT id FROM workflow_templates WHERE template_key='ACCEPTANCE_TWO_NODE'",
                Long.class
            );
            jdbc.update(
                "INSERT INTO workflow_template_versions (template_id,version_no,status,department_scope,published_at,created_by) VALUES (?,1,'DRAFT','ALL_DEPARTMENTS',NULL,1)",
                templateId
            );
            Long versionId = jdbc.queryForObject(
                "SELECT id FROM workflow_template_versions WHERE template_id=? AND version_no=1",
                Long.class,
                templateId
            );
            jdbc.update(
                "INSERT INTO template_fields (template_version_id,field_key,label,data_type,required,sequence_no) VALUES (?,'purpose','鐢ㄩ€?,'TEXT',TRUE,1)",
                versionId
            );
            jdbc.update(
                "INSERT INTO template_nodes " +
                    "(template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule) " +
                    "VALUES (?,1,'閮ㄩ棬璐熻矗浜哄鎵?,'SINGLE','DEPARTMENT_MANAGER',CAST(? AS JSON))",
                versionId,
                "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}"
            );
            jdbc.update(
                "INSERT INTO template_nodes " +
                    "(template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule) " +
                    "VALUES (?,2,'璐㈠姟鎸囧畾瀹℃壒','SINGLE','DIRECT_USER',CAST(? AS JSON))",
                versionId,
                "{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":6}"
            );
            jdbc.update(
                "UPDATE workflow_template_versions SET status='PUBLISHED', " +
                    "published_at=CURRENT_TIMESTAMP(3) WHERE id=?",
                versionId
            );
        }
        Long acceptanceVersionId = jdbc.queryForObject(
            "SELECT v.id FROM workflow_template_versions v " +
                "JOIN workflow_templates t ON t.id=v.template_id " +
                "WHERE t.template_key='ACCEPTANCE_TWO_NODE' AND v.version_no=1",
            Long.class
        );
        seedDepartmentStatisticsAccounts(passwordEncoder.encode(password));
        seedDepartmentStatisticsApplications(acceptanceVersionId);
        seedBonusWorkflowTemplate("ACCEPTANCE_MULTI_ALL", "楠屾敹浼氱娴佺▼", "ALL");
        seedBonusWorkflowTemplate(
            "ACCEPTANCE_MULTI_ANY",
            "楠屾敹鎴栫娴佺▼",
            "ANY_ONE"
        );
    }

    private void seedBonusWorkflowTemplate(String key, String name, String mode) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM workflow_templates WHERE template_key=?",
            Integer.class,
            key
        );
        if (count != null && count > 0) return;
        jdbc.update(
            "INSERT INTO workflow_templates(template_key,name,status,created_by) VALUES (?,?,'PUBLISHED',1)",
            key,
            name
        );
        Long templateId = jdbc.queryForObject(
            "SELECT id FROM workflow_templates WHERE template_key=?",
            Long.class,
            key
        );
        jdbc.update(
            "INSERT INTO workflow_template_versions(template_id,version_no,status,department_scope,published_at,created_by) " +
                "VALUES (?,1,'DRAFT','ALL_DEPARTMENTS',NULL,1)",
            templateId
        );
        Long versionId = jdbc.queryForObject(
            "SELECT id FROM workflow_template_versions WHERE template_id=? AND version_no=1",
            Long.class,
            templateId
        );
        jdbc.update(
            "INSERT INTO template_fields(template_version_id,field_key,label,data_type,required,sequence_no) " +
                "VALUES (?,'purpose','鐢ㄩ€?,'TEXT',TRUE,1)",
            versionId
        );
        jdbc.update(
            "INSERT INTO template_nodes(template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule) " +
                "VALUES (?,1,?,?,'DIRECT_USERS',CAST(? AS JSON))",
            versionId,
            "ALL".equals(mode) ? "澶氫汉浼氱" : "澶氫汉鎴栫",
            mode,
            "{\"schemaVersion\":1,\"type\":\"DIRECT_USERS\",\"userIds\":[3,7]}"
        );
        jdbc.update(
            "INSERT INTO template_nodes(template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule) " +
                "VALUES (?,2,'璐㈠姟澶嶆牳','SINGLE','DIRECT_USER',CAST(? AS JSON))",
            versionId,
            "{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":6}"
        );
        jdbc.update(
            "UPDATE workflow_template_versions SET status='PUBLISHED',published_at=CURRENT_TIMESTAMP(3) " +
                "WHERE id=? AND status='DRAFT'",
            versionId
        );
    }

    private void seedDepartmentStatisticsAccounts(String encodedPassword) {
        jdbc.update(
            "INSERT INTO departments (department_code,name,status) " +
                "SELECT ?,?,'DISABLED' WHERE NOT EXISTS " +
                "(SELECT 1 FROM departments WHERE department_code=?)",
            AcceptanceDepartmentStatisticsFixture.DISABLED_DEPARTMENT_CODE,
            "楠屾敹鍋滅敤閮ㄩ棬",
            AcceptanceDepartmentStatisticsFixture.DISABLED_DEPARTMENT_CODE
        );
        jdbc.update(
            "UPDATE departments SET name=?,status='DISABLED' WHERE department_code=?",
            "楠屾敹鍋滅敤閮ㄩ棬",
            AcceptanceDepartmentStatisticsFixture.DISABLED_DEPARTMENT_CODE
        );
        Long disabledDepartmentId = jdbc.queryForObject(
            "SELECT id FROM departments WHERE department_code=?",
            Long.class,
            AcceptanceDepartmentStatisticsFixture.DISABLED_DEPARTMENT_CODE
        );

        for (var account : AcceptanceDepartmentStatisticsFixture.ACCOUNTS) {
            Long departmentId = account.disabledDepartment()
                ? disabledDepartmentId
                : null;
            jdbc.update(
                "INSERT INTO users (department_id,username,full_name,email,password_hash,status) " +
                    "SELECT ?,?,?,?,?,? WHERE NOT EXISTS " +
                    "(SELECT 1 FROM users WHERE username=?)",
                departmentId,
                account.username(),
                account.fullName(),
                account.email(),
                encodedPassword,
                account.status(),
                account.username()
            );
            jdbc.update(
                "UPDATE users SET department_id=?,full_name=?,email=?,password_hash=?,status=? " +
                    "WHERE username=?",
                departmentId,
                account.fullName(),
                account.email(),
                encodedPassword,
                account.status(),
                account.username()
            );
            for (String roleKey : new String[] { "EMPLOYEE", "DEPARTMENT_MANAGER" }) {
                jdbc.update(
                    "INSERT INTO user_roles (user_id,role_id,granted_by) " +
                        "SELECT u.id,r.id,1 FROM users u JOIN roles r ON r.role_key=? " +
                        "WHERE u.username=? AND NOT EXISTS " +
                        "(SELECT 1 FROM user_roles ur WHERE ur.user_id=u.id AND ur.role_id=r.id)",
                    roleKey,
                    account.username()
                );
            }
        }
    }

    private void seedDepartmentStatisticsApplications(Long acceptanceVersionId) {
        for (var fixture : AcceptanceDepartmentStatisticsFixture.APPLICATIONS) {
            Long templateVersionId = "CUSTOM".equals(fixture.type())
                ? acceptanceVersionId
                : null;
            jdbc.update(
                "INSERT INTO applications " +
                    "(application_no,application_type,applicant_id,department_id,title,status," +
                    "total_amount_minor,template_version_id,submitted_at) " +
                    "SELECT ?,?,?,1,?,?,?,?,? WHERE NOT EXISTS " +
                    "(SELECT 1 FROM applications WHERE application_no=?)",
                fixture.applicationNo(),
                fixture.type(),
                fixture.applicantId(),
                fixture.title(),
                fixture.status(),
                fixture.amountMinor(),
                templateVersionId,
                Timestamp.valueOf(fixture.submittedAt()),
                fixture.applicationNo()
            );
            Long applicationId = jdbc.queryForObject(
                "SELECT id FROM applications WHERE application_no=?",
                Long.class,
                fixture.applicationNo()
            );
            seedApplicationDetails(applicationId, fixture, acceptanceVersionId);
            workflowEvidenceSeeder.seed(applicationId, fixture);
        }
    }

    private void seedApplicationDetails(
        long applicationId,
        AcceptanceDepartmentStatisticsFixture.Application fixture,
        long acceptanceVersionId
    ) {
        switch (fixture.type()) {
            case "PROCUREMENT" -> {
                jdbc.update(
                    "INSERT INTO procurement_details " +
                        "(application_id,reason,expected_date,budget_minor,single_source) " +
                        "SELECT ?,'閮ㄩ棬缁熻楠屾敹閲囪喘','2026-12-31',?,FALSE WHERE NOT EXISTS " +
                        "(SELECT 1 FROM procurement_details WHERE application_id=?)",
                    applicationId,
                    fixture.amountMinor(),
                    applicationId
                );
                jdbc.update(
                    "INSERT INTO procurement_items " +
                        "(procurement_id,item_name,specification,quantity,unit,unit_price_minor," +
                        "line_total_minor,sequence_no) " +
                        "SELECT ?,'楠屾敹鐗╁搧','缁熻澶瑰叿',1,'浠?,?,?,1 WHERE NOT EXISTS " +
                        "(SELECT 1 FROM procurement_items WHERE procurement_id=? AND sequence_no=1)",
                    applicationId,
                    fixture.amountMinor(),
                    fixture.amountMinor(),
                    applicationId
                );
            }
            case "TRAVEL" -> jdbc.update(
                "INSERT INTO travel_details " +
                    "(application_id,purpose,origin,destination,start_at,end_at,budget_minor," +
                    "duration_days,transport_mode) " +
                    "SELECT ?,'閮ㄩ棬缁熻楠屾敹宸梾','鏉窞','涓婃捣','2026-12-10 09:00:00.000'," +
                    "'2026-12-11 18:00:00.000',?,2,'RAIL' WHERE NOT EXISTS " +
                    "(SELECT 1 FROM travel_details WHERE application_id=?)",
                applicationId,
                fixture.amountMinor(),
                applicationId
            );
            case "REIMBURSEMENT" -> {
                jdbc.update(
                    "INSERT INTO reimbursement_details " +
                        "(application_id,source_application_id,explanation,budget_policy_snapshot) " +
                        "SELECT ?,NULL,'閮ㄩ棬缁熻楠屾敹鎶ラ攢','WARN_ONLY' WHERE NOT EXISTS " +
                        "(SELECT 1 FROM reimbursement_details WHERE application_id=?)",
                    applicationId,
                    applicationId
                );
                jdbc.update(
                    "INSERT INTO expense_items " +
                        "(reimbursement_id,expense_type,incurred_at,amount_minor,purpose," +
                        "no_receipt_exception,exception_reason,sequence_no) " +
                        "SELECT ?,'OTHER','2026-12-03',?,'閮ㄩ棬缁熻楠屾敹',TRUE,'楠屾敹澶瑰叿鏃犵エ鎹?,1 " +
                        "WHERE NOT EXISTS (SELECT 1 FROM expense_items " +
                        "WHERE reimbursement_id=? AND sequence_no=1)",
                    applicationId,
                    fixture.amountMinor(),
                    applicationId
                );
            }
            case "CUSTOM" -> jdbc.update(
                "INSERT INTO application_field_values " +
                    "(application_id,template_version_id,template_field_id,value_text) " +
                    "SELECT ?,?,f.id,'閮ㄩ棬缁熻楠屾敹鑷畾涔夌敤閫? FROM template_fields f " +
                    "WHERE f.template_version_id=? AND f.field_key='purpose' AND NOT EXISTS " +
                    "(SELECT 1 FROM application_field_values v " +
                    "WHERE v.application_id=? AND v.template_field_id=f.id)",
                applicationId,
                acceptanceVersionId,
                acceptanceVersionId,
                applicationId
            );
            default -> throw new IllegalStateException(
                "Unsupported acceptance application type: " + fixture.type()
            );
        }
    }
}
