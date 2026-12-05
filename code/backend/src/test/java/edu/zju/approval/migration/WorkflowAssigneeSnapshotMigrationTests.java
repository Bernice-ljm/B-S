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
class WorkflowAssigneeSnapshotMigrationTests {

    private final String baseUrl = requiredEnvironment("STAGE2A_TEST_DB_URL");
    private final String username = requiredEnvironment("STAGE2A_TEST_DB_USERNAME");
    private final String password = requiredEnvironment("STAGE2A_TEST_DB_PASSWORD");

    @Test
    void emptySchemaMigratesToV3AndEnforcesSnapshotAndTaskConstraints() throws Exception {
        String schema = newSchemaName("v3_constraints");
        createSchema(schema);
        try {
            Flyway flyway = flyway(schema, "3");
            flyway.migrate();

            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("3");
            try (Connection connection = connect(schema)) {
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.columns
                        WHERE table_schema = DATABASE() AND table_name = 'workflow_node_tasks'
                          AND column_name IN ('assignee_snapshot_id', 'initial_assignee_id')
                          AND is_nullable = 'NO'
                        """)).isEqualTo(2L);
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.table_constraints
                        WHERE constraint_schema = DATABASE()
                          AND constraint_name IN (
                            'uk_assignment_id_user', 'uk_node_snapshot_assignee',
                            'uk_node_snapshot_sequence', 'uk_snapshot_identity',
                            'fk_snapshot_assignment_user', 'uk_task_snapshot',
                            'fk_task_snapshot_identity', 'ck_task_initial_assignment')
                        """)).isEqualTo(8L);

                insertFixture(connection);
                execute(connection, """
                        INSERT INTO workflow_node_assignees
                            (id, node_id, assignee_id, assignee_sequence_no, resolution_type)
                        VALUES (1001, 101, 2, 1, 'DIRECT_USER')
                        """);
                execute(connection, """
                        INSERT INTO workflow_node_assignees
                            (id, node_id, assignee_id, assignee_sequence_no,
                             resolution_type, source_assignment_id)
                        VALUES (1002, 101, 3, 2, 'POSITION_ASSIGNMENT', 1)
                        """);
                execute(connection, """
                        INSERT INTO workflow_node_assignees
                            (id, node_id, assignee_id, assignee_sequence_no, resolution_type)
                        VALUES (1003, 102, 2, 1, 'DIRECT_USER')
                        """);
                execute(connection, """
                        INSERT INTO workflow_node_tasks
                            (id, node_id, assignee_snapshot_id, initial_assignee_id,
                             assignee_id, status)
                        VALUES (2001, 101, 1001, 2, 2, 'PENDING')
                        """);

                assertSqlFails(connection, """
                        INSERT INTO workflow_node_assignees
                            (node_id, assignee_id, assignee_sequence_no, resolution_type)
                        VALUES (101, 2, 3, 'DIRECT_USER')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_assignees
                            (node_id, assignee_id, assignee_sequence_no, resolution_type)
                        VALUES (101, 4, 2, 'DIRECT_USER')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_assignees
                            (node_id, assignee_id, assignee_sequence_no,
                             resolution_type, source_assignment_id)
                        VALUES (101, 4, 3, 'POSITION_ASSIGNMENT', 1)
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_assignees
                            (node_id, assignee_id, assignee_sequence_no,
                             resolution_type, source_assignment_id)
                        VALUES (101, 4, 3, 'DIRECT_USER', 1)
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_assignees
                            (node_id, assignee_id, assignee_sequence_no, resolution_type)
                        VALUES (101, 4, 3, 'POSITION_ASSIGNMENT')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_assignees
                            (node_id, assignee_id, assignee_sequence_no, resolution_type)
                        VALUES (101, 4, 0, 'DIRECT_USER')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_assignees
                            (node_id, assignee_id, assignee_sequence_no, resolution_type)
                        VALUES (9999, 4, 3, 'DIRECT_USER')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_assignees
                            (node_id, assignee_id, assignee_sequence_no, resolution_type)
                        VALUES (101, 9999, 3, 'DIRECT_USER')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_tasks
                            (node_id, assignee_snapshot_id, initial_assignee_id,
                             assignee_id, status)
                        VALUES (101, 1001, 2, 2, 'PENDING')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_tasks
                            (node_id, assignee_snapshot_id, initial_assignee_id,
                             assignee_id, status)
                        VALUES (101, 1001, 3, 3, 'PENDING')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_tasks
                            (node_id, assignee_snapshot_id, initial_assignee_id,
                             assignee_id, status)
                        VALUES (102, 1001, 2, 2, 'PENDING')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_node_tasks
                            (node_id, assignee_snapshot_id, initial_assignee_id,
                             assignee_id, status)
                        VALUES (101, 1002, 3, 4, 'PENDING')
                        """);

                execute(connection, """
                        UPDATE workflow_node_tasks
                        SET assignee_id = 4, transferred_from_id = 2
                        WHERE id = 2001
                        """);
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM workflow_node_tasks
                        WHERE id = 2001 AND assignee_snapshot_id = 1001
                          AND initial_assignee_id = 2 AND assignee_id = 4
                          AND transferred_from_id = 2
                        """)).isEqualTo(1L);

                execute(connection, "UPDATE users SET status = 'DISABLED' WHERE id = 2");
                execute(connection, "UPDATE position_assignments SET ended_at = CURRENT_TIMESTAMP(3) WHERE id = 1");
                execute(connection, """
                        UPDATE workflow_node_tasks
                        SET status = 'APPROVED', acted_at = CURRENT_TIMESTAMP(3)
                        WHERE id = 2001
                        """);
                execute(connection, """
                        UPDATE workflow_instance_nodes
                        SET status = 'APPROVED', acted_at = CURRENT_TIMESTAMP(3)
                        WHERE id = 101
                        """);
                execute(connection, """
                        UPDATE workflow_instances
                        SET status = 'APPROVED', completed_at = CURRENT_TIMESTAMP(3)
                        WHERE id = 21
                        """);
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM workflow_node_assignees WHERE id IN (1001, 1002, 1003)"))
                        .isEqualTo(3L);
                assertSqlFails(connection, "DELETE FROM users WHERE id = 2");
                assertSqlFails(connection, "DELETE FROM position_assignments WHERE id = 1");
                assertSqlFails(connection, "DELETE FROM workflow_instance_nodes WHERE id = 101");
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void nonEmptyTaskTableStopsBeforePersistentV3Ddl() throws Exception {
        String schema = newSchemaName("v3_precheck");
        createSchema(schema);
        try {
            Flyway v2 = flyway(schema, "2");
            v2.migrate();
            try (Connection connection = connect(schema)) {
                insertFixture(connection);
                execute(connection, """
                        INSERT INTO workflow_node_tasks (id, node_id, assignee_id, status)
                        VALUES (2001, 101, 2, 'PENDING')
                        """);
            }

            assertThatThrownBy(() -> flyway(schema, null).migrate())
                    .hasMessageContaining("ck_v3_task_table_empty");

            try (Connection connection = connect(schema)) {
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.tables
                        WHERE table_schema = DATABASE()
                          AND table_name = 'workflow_node_assignees'
                        """)).isZero();
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.columns
                        WHERE table_schema = DATABASE()
                          AND table_name = 'workflow_node_tasks'
                          AND column_name IN ('assignee_snapshot_id', 'initial_assignee_id')
                        """)).isZero();
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.statistics
                        WHERE table_schema = DATABASE()
                          AND table_name = 'position_assignments'
                          AND index_name = 'uk_assignment_id_user'
                        """)).isZero();
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM flyway_schema_history
                        WHERE version = '3' AND success = 1
                        """)).isZero();
            }
        } finally {
            dropSchema(schema);
        }
    }

    private void insertFixture(Connection connection) throws SQLException {
        execute(connection, """
                INSERT INTO applications
                    (id, application_no, application_type, applicant_id,
                     department_id, title, status, submitted_at)
                VALUES (11, 'MIG-11', 'PROCUREMENT', 1, 1, 'Migration test',
                        'IN_APPROVAL', CURRENT_TIMESTAMP(3))
                """);
        execute(connection, """
                INSERT INTO workflow_instances
                    (id, application_id, fixed_workflow_version_key, status)
                VALUES (21, 11, 'MIGRATION_TEST_V1', 'PENDING')
                """);
        execute(connection, """
                INSERT INTO workflow_instance_nodes
                    (id, instance_id, sequence_no, node_name, approval_mode,
                     condition_result_snapshot, rule_snapshot, status)
                VALUES
                    (101, 21, 1, 'First', 'ALL', TRUE, JSON_OBJECT(), 'PENDING'),
                    (102, 21, 2, 'Second', 'SINGLE', TRUE, JSON_OBJECT(), 'WAITING')
                """);
        execute(connection, "UPDATE workflow_instances SET current_node_id = 101 WHERE id = 21");
    }

    private Flyway flyway(String schema, String target) {
        var configuration = Flyway.configure()
                .dataSource(databaseUrl(schema), username, password)
                .locations("classpath:db/migration")
                .validateMigrationNaming(true);
        if (target != null) {
            configuration.target(target);
        }
        return configuration.load();
    }

    private Connection connect(String schema) throws SQLException {
        return DriverManager.getConnection(databaseUrl(schema), username, password);
    }

    private void createSchema(String schema) throws SQLException {
        try (Connection connection = DriverManager.getConnection(serverUrl(), username, password)) {
            execute(connection, "CREATE DATABASE " + schema
                    + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }
    }

    private void dropSchema(String schema) throws SQLException {
        try (Connection connection = DriverManager.getConnection(serverUrl(), username, password)) {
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

    private String serverUrl() {
        return databaseUrl("");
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

    private static void assertSqlFails(Connection connection, String sql) {
        assertThatThrownBy(() -> execute(connection, sql)).isInstanceOf(SQLException.class);
    }

    private static String newSchemaName(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "");
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing environment variable: " + name);
        }
        return value;
    }
}
