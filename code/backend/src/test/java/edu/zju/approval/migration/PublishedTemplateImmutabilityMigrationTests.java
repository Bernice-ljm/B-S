package edu.zju.approval.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
class PublishedTemplateImmutabilityMigrationTests {
    private final String baseUrl = required("STAGE2A_TEST_DB_URL");
    private final String username = required("STAGE2A_TEST_DB_USERNAME");
    private final String password = required("STAGE2A_TEST_DB_PASSWORD");

    @Test
    void v7KeepsDraftsEditableAndFreezesPublishedVersionContent() throws Exception {
        String schema = "v7_template_" + UUID.randomUUID().toString().replace("-", "");
        createSchema(schema);
        try {
            Flyway.configure().dataSource(databaseUrl(schema), username, password)
                    .locations("classpath:db/migration").target("8")
                    .validateMigrationNaming(true).load().migrate();
            try (Connection connection = connect(schema)) {
                execute(connection, "INSERT INTO workflow_templates (id,template_key,name,status,created_by) "
                        + "VALUES (9701,'V7_TEMPLATE','V7 template','DRAFT',1)");
                execute(connection, "INSERT INTO workflow_template_versions "
                        + "(id,template_id,version_no,status,department_scope,created_by) "
                        + "VALUES (9702,9701,1,'DRAFT','SELECTED_DEPARTMENTS',1)");
                execute(connection, "INSERT INTO template_fields "
                        + "(id,template_version_id,field_key,label,data_type,required,sequence_no) "
                        + "VALUES (9703,9702,'purpose','Purpose','TEXT',TRUE,1)");
                execute(connection, "INSERT INTO template_nodes "
                        + "(id,template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule) "
                        + "VALUES (9704,9702,1,'Manager','SINGLE','DEPARTMENT_MANAGER',"
                        + "JSON_OBJECT('schemaVersion',1,'type','APPLICANT_DEPARTMENT_DUTY'))");
                execute(connection, "INSERT INTO workflow_template_version_departments "
                        + "(template_version_id,department_id,scope_type) VALUES (9702,1,'SELECTED_DEPARTMENTS')");

                execute(connection, "UPDATE template_fields SET label='Draft purpose' WHERE id=9703");
                execute(connection, "UPDATE template_nodes SET node_name='Draft manager' WHERE id=9704");
                execute(connection, "DELETE FROM workflow_template_version_departments "
                        + "WHERE template_version_id=9702 AND department_id=1");
                execute(connection, "INSERT INTO workflow_template_version_departments "
                        + "(template_version_id,department_id,scope_type) VALUES (9702,1,'SELECTED_DEPARTMENTS')");

                execute(connection, "UPDATE workflow_template_versions SET status='PUBLISHED', "
                        + "published_at=CURRENT_TIMESTAMP(3) WHERE id=9702");

                assertFails(connection, "UPDATE workflow_template_versions SET version_no=2 WHERE id=9702");
                assertFails(connection, "DELETE FROM workflow_template_versions WHERE id=9702");
                assertFails(connection, "INSERT INTO template_fields "
                        + "(template_version_id,field_key,label,data_type,required,sequence_no) "
                        + "VALUES (9702,'late','Late','TEXT',FALSE,2)");
                assertFails(connection, "UPDATE template_fields SET label='Changed' WHERE id=9703");
                assertFails(connection, "DELETE FROM template_fields WHERE id=9703");
                assertFails(connection, "INSERT INTO template_nodes "
                        + "(template_version_id,sequence_no,node_name,approval_mode,duty_key,assignee_rule) "
                        + "VALUES (9702,2,'Late','SINGLE','DEPARTMENT_MANAGER',"
                        + "JSON_OBJECT('schemaVersion',1,'type','APPLICANT_DEPARTMENT_DUTY'))");
                assertFails(connection, "UPDATE template_nodes SET node_name='Changed' WHERE id=9704");
                assertFails(connection, "DELETE FROM template_nodes WHERE id=9704");
                assertFails(connection, "INSERT INTO workflow_template_version_departments "
                        + "(template_version_id,department_id,scope_type) VALUES (9702,2,'SELECTED_DEPARTMENTS')");
                assertFails(connection, "UPDATE workflow_template_version_departments SET department_id=2 "
                        + "WHERE template_version_id=9702 AND department_id=1");
                assertFails(connection, "DELETE FROM workflow_template_version_departments "
                        + "WHERE template_version_id=9702 AND department_id=1");

                execute(connection, "UPDATE workflow_template_versions SET status='DISABLED' WHERE id=9702");
                assertThat(scalar(connection, "SELECT COUNT(*) FROM workflow_template_versions "
                        + "WHERE id=9702 AND status='DISABLED'")).isEqualTo(1);
                assertFails(connection, "UPDATE workflow_template_versions SET status='PUBLISHED' WHERE id=9702");

                execute(connection, "INSERT INTO workflow_template_versions "
                        + "(id,template_id,version_no,status,created_by) VALUES (9705,9701,2,'DRAFT',1)");
                execute(connection, "DELETE FROM workflow_template_versions WHERE id=9705");
                assertThat(scalar(connection, "SELECT COUNT(*) FROM workflow_template_versions WHERE id=9705"))
                        .isZero();
            }
        } finally {
            dropSchema(schema);
        }
    }

    private Connection connect(String schema) throws SQLException {
        return DriverManager.getConnection(databaseUrl(schema), username, password);
    }

    private void createSchema(String schema) throws SQLException {
        try (Connection connection = connect("")) {
            execute(connection, "CREATE DATABASE " + schema
                    + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }
    }

    private void dropSchema(String schema) throws SQLException {
        try (Connection connection = connect("")) {
            execute(connection, "DROP DATABASE " + schema);
        }
    }

    private String databaseUrl(String schema) {
        int query = baseUrl.indexOf('?');
        int end = query < 0 ? baseUrl.length() : query;
        int slash = baseUrl.lastIndexOf('/', end - 1);
        return baseUrl.substring(0, slash + 1) + schema + (query < 0 ? "" : baseUrl.substring(query));
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static long scalar(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }

    private static void assertFails(Connection connection, String sql) {
        assertThatThrownBy(() -> execute(connection, sql)).isInstanceOf(SQLException.class);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required");
        }
        return value;
    }
}
