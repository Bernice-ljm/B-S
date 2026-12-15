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
class WorkflowSnapshotPersistenceMigrationTests {
    private final String baseUrl = required("STAGE2A_TEST_DB_URL");
    private final String username = required("STAGE2A_TEST_DB_USERNAME");
    private final String password = required("STAGE2A_TEST_DB_PASSWORD");

    @Test
    void v5MarksExistingRowsLegacyWithoutInventingSnapshotsAndRequiresExplicitFutureState() throws Exception {
        String schema = "v5_snapshot_" + UUID.randomUUID().toString().replace("-", "");
        createSchema(schema);
        try {
            flyway(schema, "4").migrate();
            try (Connection connection = connect(schema)) {
                execute(connection, "INSERT INTO applications (id, application_no, application_type, applicant_id, department_id, title, status, submitted_at) VALUES (8101, 'V5-8101', 'PROCUREMENT', 1, 1, 'legacy', 'IN_APPROVAL', CURRENT_TIMESTAMP(3))");
                execute(connection, "INSERT INTO workflow_instances (id, application_id, fixed_workflow_version_key, status) VALUES (8201, 8101, 'LEGACY_V1', 'PENDING')");
                execute(connection, "INSERT INTO workflow_instance_nodes (id, instance_id, sequence_no, node_name, approval_mode, condition_result_snapshot, rule_snapshot, status) VALUES (8301, 8201, 1, 'legacy', 'SINGLE', TRUE, JSON_OBJECT(), 'WAITING')");
            }
            flyway(schema, null).migrate();
            try (Connection connection = connect(schema)) {
                assertThat(scalar(connection, "SELECT COUNT(*) FROM workflow_instances WHERE id=8201 AND definition_snapshot_state='LEGACY_MISSING' AND definition_snapshot IS NULL AND definition_snapshot_hash IS NULL")).isEqualTo(1);
                assertThat(scalar(connection, "SELECT COUNT(*) FROM workflow_instance_nodes WHERE id=8301 AND rule_snapshot_state='LEGACY_MISSING' AND node_definition_hash IS NULL")).isEqualTo(1);
                execute(connection, "INSERT INTO applications (id, application_no, application_type, applicant_id, department_id, title) VALUES (8102, 'V5-8102', 'PROCUREMENT', 1, 1, 'new one'), (8103, 'V5-8103', 'PROCUREMENT', 1, 1, 'new two')");
                assertThatThrownBy(() -> execute(connection, "INSERT INTO workflow_instances (application_id, fixed_workflow_version_key, status) VALUES (8102, 'NEW_V1', 'PENDING')"))
                        .isInstanceOf(SQLException.class);
                assertThatThrownBy(() -> execute(connection, "INSERT INTO workflow_instances (application_id, fixed_workflow_version_key, definition_snapshot_state, status) VALUES (8103, 'NEW_V1', 'LEGACY_MISSING', 'PENDING')"))
                        .isInstanceOf(SQLException.class);
                assertThat(scalar(connection, "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name IN ('trg_workflow_instance_snapshot_ready','trg_workflow_node_snapshot_ready','trg_workflow_instance_snapshot_no_downgrade','trg_workflow_node_snapshot_no_downgrade')")).isEqualTo(4);
            }
        } finally {
            dropSchema(schema);
        }
    }

    private Flyway flyway(String schema, String target) {
        var configuration = Flyway.configure().dataSource(databaseUrl(schema), username, password)
                .locations("classpath:db/migration").validateMigrationNaming(true);
        configuration.target(target == null ? "8" : target);
        return configuration.load();
    }
    private Connection connect(String schema) throws SQLException {
        return DriverManager.getConnection(databaseUrl(schema), username, password);
    }
    private void createSchema(String schema) throws SQLException {
        try (Connection connection = DriverManager.getConnection(databaseUrl(""), username, password)) {
            execute(connection, "CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }
    }
    private void dropSchema(String schema) throws SQLException {
        try (Connection connection = DriverManager.getConnection(databaseUrl(""), username, password)) {
            execute(connection, "DROP DATABASE " + schema);
        }
    }
    private String databaseUrl(String schema) {
        int query = baseUrl.indexOf('?');
        int end = query < 0 ? baseUrl.length() : query;
        int slash = baseUrl.lastIndexOf('/', end - 1);
        String suffix = query < 0 ? "" : baseUrl.substring(query);
        return baseUrl.substring(0, slash + 1) + schema + suffix;
    }
    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) { statement.execute(sql); }
    }
    private static long scalar(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
            result.next(); return result.getLong(1);
        }
    }
    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name);
        return value;
    }
}
