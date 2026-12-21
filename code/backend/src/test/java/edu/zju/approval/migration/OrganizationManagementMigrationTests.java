package edu.zju.approval.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "V9_MIGRATION_EXECUTION_APPROVED", matches = "true")
class OrganizationManagementMigrationTests {
    private static final Pattern ISOLATED_BASE_URL = Pattern.compile(
            "^jdbc:mysql://127\\.0\\.0\\.1:(\\d{2,5})/([a-z0-9_]+)(?:\\?.*)?$");

    private final String baseUrl = required("V9_MIGRATION_DB_URL");
    private final String username = required("V9_MIGRATION_DB_USERNAME");
    private final String password = required("V9_MIGRATION_DB_PASSWORD");
    private final String expectedServerUuid = required("V9_MIGRATION_SERVER_UUID");
    private final String runId = required("V9_MIGRATION_RUN_ID");
    private final String baseSchema = required("V9_MIGRATION_BASE_SCHEMA");
    private final String schemaPrefix = required("V9_MIGRATION_SCHEMA_PREFIX");

    @Test
    void emptySchemaMigratesThroughV9AndSecondMigrationIsNoOp() throws Exception {
        String schema = newSchema("empty");
        createSchema(schema);
        try {
            Flyway flyway = flyway(schema, null);
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(9);
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("9");
            flyway.validate();

            try (Connection connection = connect(schema)) {
                assertV9Structure(connection);
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM flyway_schema_history WHERE version='9' AND success=1 AND checksum IS NOT NULL"))
                        .isEqualTo(1);
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM organization_command_locks WHERE lock_key='DEPARTMENT_HIERARCHY'"))
                        .isEqualTo(1);
            }

            assertThat(flyway.migrate().migrationsExecuted).isZero();
            try (Connection connection = connect(schema)) {
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM organization_command_locks WHERE lock_key='DEPARTMENT_HIERARCHY'"))
                        .isEqualTo(1);
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM flyway_schema_history WHERE success=1"))
                        .isEqualTo(9);
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void v8UpgradePreservesHistoricalRowsAndInitializesVersionsToZero() throws Exception {
        String schema = newSchema("upgrade");
        createSchema(schema);
        try {
            flyway(schema, "8").migrate();
            String usersBefore;
            String departmentsBefore;
            String approvalsBefore;
            long assignmentsBefore;
            try (Connection connection = connect(schema)) {
                usersBefore = text(connection,
                        "SELECT GROUP_CONCAT(CONCAT(id,':',COALESCE(department_id,'NULL'),':',status) ORDER BY id) FROM users");
                departmentsBefore = text(connection,
                        "SELECT GROUP_CONCAT(CONCAT(id,':',department_code,':',status) ORDER BY id) FROM departments");
                approvalsBefore = text(connection,
                        "SELECT GROUP_CONCAT(CONCAT(id,':',department_id,':',duty_key,':',status) ORDER BY id) FROM approval_positions");
                assignmentsBefore = scalar(connection, "SELECT COUNT(*) FROM position_assignments");
            }

            assertThat(flyway(schema, null).migrate().migrationsExecuted).isEqualTo(1);
            try (Connection connection = connect(schema)) {
                assertThat(text(connection,
                        "SELECT GROUP_CONCAT(CONCAT(id,':',COALESCE(department_id,'NULL'),':',status) ORDER BY id) FROM users"))
                        .isEqualTo(usersBefore);
                assertThat(text(connection,
                        "SELECT GROUP_CONCAT(CONCAT(id,':',department_code,':',status) ORDER BY id) FROM departments"))
                        .isEqualTo(departmentsBefore);
                assertThat(text(connection,
                        "SELECT GROUP_CONCAT(CONCAT(id,':',department_id,':',duty_key,':',status) ORDER BY id) FROM approval_positions"))
                        .isEqualTo(approvalsBefore);
                assertThat(scalar(connection, "SELECT COUNT(*) FROM position_assignments"))
                        .isEqualTo(assignmentsBefore);
                assertThat(scalar(connection, "SELECT COUNT(*) FROM departments WHERE row_version=0"))
                        .isEqualTo(scalar(connection, "SELECT COUNT(*) FROM departments"));
                assertThat(scalar(connection, "SELECT COUNT(*) FROM users WHERE organization_version=0"))
                        .isEqualTo(scalar(connection, "SELECT COUNT(*) FROM users"));
                assertThat(scalar(connection, "SELECT COUNT(*) FROM job_positions")).isZero();
                assertThat(scalar(connection, "SELECT COUNT(*) FROM user_job_assignments")).isZero();
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void preflightRejectsSelfParentBeforePermanentDdl() throws Exception {
        String schema = newSchema("self");
        createSchema(schema);
        try {
            flyway(schema, "8").migrate();
            try (Connection connection = connect(schema)) {
                execute(connection, "UPDATE departments SET parent_id=id WHERE id=1");
            }

            assertThatThrownBy(() -> flyway(schema, null).migrate())
                    .isInstanceOf(FlywayException.class)
                    .hasMessageContaining("DEPARTMENT_SELF_PARENT:id=1");
            assertNoPersistentV9Changes(schema);
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void preflightRejectsMultiNodeDepartmentCycleBeforePermanentDdl() throws Exception {
        String schema = newSchema("cycle");
        createSchema(schema);
        try {
            flyway(schema, "8").migrate();
            try (Connection connection = connect(schema)) {
                execute(connection, "UPDATE departments SET parent_id=2 WHERE id=1");
                execute(connection, "UPDATE departments SET parent_id=1 WHERE id=2");
            }

            assertThatThrownBy(() -> flyway(schema, null).migrate())
                    .isInstanceOf(FlywayException.class)
                    .hasMessageContaining("DEPARTMENT_CYCLE");
            assertNoPersistentV9Changes(schema);
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void preflightRejectsThreeNodeCycleBeforePermanentDdl() throws Exception {
        String schema = newSchema("cycle3");
        createSchema(schema);
        try {
            flyway(schema, "8").migrate();
            try (Connection connection = connect(schema)) {
                execute(connection, "INSERT INTO departments (id,department_code,name,parent_id,status) " +
                        "VALUES (9001,'CYCLE_A','Cycle A',NULL,'ACTIVE')");
                execute(connection, "INSERT INTO departments (id,department_code,name,parent_id,status) " +
                        "VALUES (9002,'CYCLE_B','Cycle B',9001,'ACTIVE')");
                execute(connection, "INSERT INTO departments (id,department_code,name,parent_id,status) " +
                        "VALUES (9003,'CYCLE_C','Cycle C',9002,'ACTIVE')");
                execute(connection, "UPDATE departments SET parent_id=9003 WHERE id=9001");
            }

            assertThatThrownBy(() -> flyway(schema, null).migrate())
                    .isInstanceOf(FlywayException.class)
                    .hasMessageContaining("DEPARTMENT_CYCLE")
                    .hasMessageContaining("start=9001");
            assertNoPersistentV9Changes(schema);
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void adjacentHalfOpenApprovalIntervalsDoNotOverlap() throws Exception {
        String schema = newSchema("adjacent");
        createSchema(schema);
        try {
            flyway(schema, "8").migrate();
            try (Connection connection = connect(schema)) {
                execute(connection, "UPDATE approval_positions SET effective_to='2026-06-01 00:00:00.000' WHERE id=1");
                execute(connection, "INSERT INTO approval_positions " +
                        "(id,department_id,duty_key,effective_from,effective_to,status) " +
                        "VALUES (9001,1,'DEPARTMENT_MANAGER','2026-06-01 00:00:00.000',NULL,'ACTIVE')");
            }
            assertThat(flyway(schema, null).migrate().migrationsExecuted).isEqualTo(1);
            try (Connection connection = connect(schema)) {
                assertV9Structure(connection);
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void preflightRejectsActiveApprovalPositionOverlapBeforePermanentDdl() throws Exception {
        String schema = newSchema("overlap");
        createSchema(schema);
        try {
            flyway(schema, "8").migrate();
            try (Connection connection = connect(schema)) {
                execute(connection, "INSERT INTO approval_positions " +
                        "(id,department_id,duty_key,effective_from,effective_to,status) " +
                        "VALUES (9001,1,'DEPARTMENT_MANAGER','2026-06-01 00:00:00.000',NULL,'ACTIVE')");
            }

            assertThatThrownBy(() -> flyway(schema, null).migrate())
                    .isInstanceOf(FlywayException.class)
                    .hasMessageContaining("ACTIVE_APPROVAL_POSITION_OVERLAP")
                    .hasMessageContaining("ids=1,9001");
            assertNoPersistentV9Changes(schema);
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void generatedColumnAndConstraintsKeepOneActivePrimaryAndPreserveHistory() throws Exception {
        String schema = newSchema("constraints");
        createSchema(schema);
        try {
            flyway(schema, null).migrate();
            try (Connection connection = connect(schema)) {
                execute(connection, "INSERT INTO job_positions " +
                        "(id,position_code,department_id,name) VALUES " +
                        "(9101,'RD_ENGINEER',1,'研发工程师'),(9102,'RD_ANALYST',1,'研发分析师')");
                execute(connection, "INSERT INTO user_job_assignments " +
                        "(id,user_id,position_id,assigned_at,assigned_by) " +
                        "VALUES (9201,2,9101,'2026-12-10 10:00:00.000',1)");

                assertSqlFails(connection, "INSERT INTO user_job_assignments " +
                        "(user_id,position_id,assigned_at,assigned_by) " +
                        "VALUES (2,9102,'2026-12-10 11:00:00.000',1)");

                execute(connection, "UPDATE user_job_assignments " +
                        "SET ended_at='2026-12-10 12:00:00.000',ended_by=1 WHERE id=9201");
                execute(connection, "INSERT INTO user_job_assignments " +
                        "(id,user_id,position_id,assigned_at,assigned_by) " +
                        "VALUES (9202,2,9102,'2026-12-10 12:00:00.001',1)");

                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM user_job_assignments WHERE user_id=2")).isEqualTo(2);
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM user_job_assignments WHERE user_id=2 AND ended_at IS NULL AND active_primary_user_id=2"))
                        .isEqualTo(1);
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM user_job_assignments WHERE id=9201 AND ended_at IS NOT NULL AND active_primary_user_id IS NULL"))
                        .isEqualTo(1);

                execute(connection, "INSERT INTO user_job_assignments " +
                        "(id,user_id,position_id,assigned_at,ended_at,assigned_by,ended_by) " +
                        "VALUES (9203,3,9101,'2026-12-08 10:00:00.000','2026-12-08 11:00:00.000',1,1)," +
                        "(9204,3,9102,'2026-12-09 10:00:00.000','2026-12-09 11:00:00.000',1,1)");
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM user_job_assignments WHERE user_id=3 AND ended_at IS NOT NULL AND active_primary_user_id IS NULL"))
                        .isEqualTo(2);

                assertSqlFails(connection, "INSERT INTO user_job_assignments " +
                        "(user_id,position_id,assignment_type,assigned_at,assigned_by) " +
                        "VALUES (3,9101,'BACKUP','2026-12-10 10:00:00.000',1)");
                assertSqlFails(connection, "INSERT INTO user_job_assignments " +
                        "(user_id,position_id,assigned_at,ended_at,assigned_by,ended_by) " +
                        "VALUES (3,9101,'2026-12-10 10:00:00.000','2026-12-10 09:00:00.000',1,1)");
                assertSqlFails(connection, "INSERT INTO user_job_assignments " +
                        "(user_id,position_id,assigned_at,ended_at,assigned_by,ended_by) " +
                        "VALUES (4,9101,'2026-12-10 10:00:00.000',NULL,1,1)");
                assertSqlFails(connection, "INSERT INTO user_job_assignments " +
                        "(user_id,position_id,assigned_at,ended_at,assigned_by,ended_by) " +
                        "VALUES (4,9101,'2026-12-10 10:00:00.000','2026-12-10 11:00:00.000',1,NULL)");
                assertSqlFails(connection, "INSERT INTO user_job_assignments " +
                        "(user_id,position_id,assigned_at,assigned_by) " +
                        "VALUES (999999,9101,'2026-12-10 10:00:00.000',1)");
                assertSqlFails(connection, "UPDATE departments SET row_version=-1 WHERE id=1");
                assertSqlFails(connection, "UPDATE users SET organization_version=-1 WHERE id=1");
                assertSqlFails(connection, "UPDATE job_positions SET status='UNKNOWN' WHERE id=9101");
                assertSqlFails(connection, "DELETE FROM departments WHERE id=1");
                assertSqlFails(connection, "DELETE FROM job_positions WHERE id=9102");
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void partialV9ShapeIsDetectedAndRejectedInsteadOfBlindlyRetried() throws Exception {
        String schema = newSchema("partial");
        createSchema(schema);
        try {
            flyway(schema, "8").migrate();
            try (Connection connection = connect(schema)) {
                execute(connection, "ALTER TABLE departments " +
                        "ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0 AFTER status, " +
                        "ADD CONSTRAINT ck_departments_row_version CHECK (row_version >= 0), " +
                        "ADD CONSTRAINT ck_department_not_self_parent CHECK (parent_id IS NULL OR parent_id <> id)");
                assertThat(detectV9State(connection)).isEqualTo("PARTIAL");
            }

            assertThatThrownBy(() -> flyway(schema, null).migrate())
                    .isInstanceOf(FlywayException.class)
                    .hasMessageContaining("V9_OBJECT_ALREADY_EXISTS:column=departments.row_version");
            try (Connection connection = connect(schema)) {
                assertThat(detectV9State(connection)).isEqualTo("PARTIAL");
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM flyway_schema_history WHERE version='9' AND success=1"))
                        .isZero();
            }
        } finally {
            dropSchema(schema);
        }
    }

    private void assertV9Structure(Connection connection) throws SQLException {
        assertThat(scalar(connection,
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() " +
                        "AND table_name='departments' AND column_name='row_version' " +
                        "AND column_type='bigint' AND is_nullable='NO' AND column_default='0'"))
                .isEqualTo(1);
        assertThat(scalar(connection,
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() " +
                        "AND table_name='users' AND column_name='organization_version' " +
                        "AND column_type='bigint' AND is_nullable='NO' AND column_default='0'"))
                .isEqualTo(1);
        assertThat(scalar(connection,
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() " +
                        "AND table_name IN ('organization_command_locks','job_positions','user_job_assignments')"))
                .isEqualTo(3);
        assertThat(scalar(connection,
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() " +
                        "AND table_name='user_job_assignments' AND column_name='active_primary_user_id' " +
                        "AND extra LIKE '%STORED GENERATED%'"))
                .isEqualTo(1);
        for (String constraint : new String[]{
                "ck_departments_row_version", "ck_department_not_self_parent",
                "ck_users_organization_version", "uk_job_position_code",
                "uk_job_position_department_name", "fk_job_position_department",
                "ck_job_position_status", "ck_job_position_row_version",
                "uk_user_job_active_primary", "uk_user_job_assignment_start",
                "fk_user_job_assignment_user", "fk_user_job_assignment_position",
                "fk_user_job_assignment_assigner", "fk_user_job_assignment_ender",
                "ck_user_job_assignment_type", "ck_user_job_assignment_end"}) {
            assertThat(scalar(connection,
                    "SELECT COUNT(*) FROM information_schema.table_constraints " +
                            "WHERE constraint_schema=DATABASE() AND constraint_name='" + constraint + "'"))
                    .as("constraint %s", constraint)
                    .isEqualTo(1);
        }
        assertThat(scalar(connection,
                "SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() " +
                        "AND table_name='user_job_assignments' " +
                        "AND index_name IN ('uk_user_job_active_primary','uk_user_job_assignment_start'," +
                        "'idx_user_job_position_end','idx_user_job_user_end')"))
                .isEqualTo(8);
    }

    private void assertNoPersistentV9Changes(String schema) throws SQLException {
        try (Connection connection = connect(schema)) {
            assertThat(scalar(connection,
                    "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() " +
                            "AND ((table_name='departments' AND column_name='row_version') " +
                            "OR (table_name='users' AND column_name='organization_version'))"))
                    .isZero();
            assertThat(scalar(connection,
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() " +
                            "AND table_name IN ('organization_command_locks','job_positions','user_job_assignments')"))
                    .isZero();
            assertThat(scalar(connection,
                    "SELECT COUNT(*) FROM flyway_schema_history WHERE version='9' AND success=1"))
                    .isZero();
        }
    }

    private String detectV9State(Connection connection) throws SQLException {
        long objectCount = scalar(connection,
                "SELECT " +
                        "(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='departments' AND column_name='row_version') + " +
                        "(SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users' AND column_name='organization_version') + " +
                        "(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('organization_command_locks','job_positions','user_job_assignments'))");
        if (objectCount == 0) return "ABSENT";
        if (objectCount == 5) return "COMPLETE_SHAPE";
        return "PARTIAL";
    }

    private Flyway flyway(String schema, String target) throws SQLException {
        assertIsolatedTarget();
        var configuration = Flyway.configure()
                .dataSource(databaseUrl(schema), username, password)
                .locations("classpath:db/migration")
                .baselineOnMigrate(false)
                .outOfOrder(false)
                .cleanDisabled(true)
                .validateOnMigrate(true)
                .validateMigrationNaming(true);
        if (target != null) configuration.target(target);
        return configuration.load();
    }

    private void assertIsolatedTarget() throws SQLException {
        Matcher matcher = ISOLATED_BASE_URL.matcher(baseUrl);
        if (!matcher.matches()) {
            throw new IllegalStateException("V9 Migration base URL is not an isolated loopback mysql schema.");
        }
        int port = Integer.parseInt(matcher.group(1));
        if (port == 3306 || port == 33060 || port == 13317 || port == 14327) {
            throw new IllegalStateException("V9 Migration base URL uses a protected port.");
        }
        if (!matcher.group(2).equals(baseSchema) || !baseSchema.equals(schemaPrefix + "control")) {
            throw new IllegalStateException("V9 Migration base schema is outside the run prefix.");
        }
        if (!runId.matches("6a1c-migration-[0-9]{8}T[0-9]{6}Z-[0-9a-f]{8}")) {
            throw new IllegalStateException("V9 Migration run ID is invalid.");
        }
        if (!schemaPrefix.matches("it_v9_[a-z0-9_]{8,40}_")) {
            throw new IllegalStateException("V9 Migration schema prefix is invalid.");
        }
        try (Connection connection = DriverManager.getConnection(baseUrl, username, password);
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT @@version,@@server_uuid,DATABASE(),CURRENT_USER()")) {
            result.next();
            assertThat(result.getString(1)).startsWith("8.4.13");
            assertThat(result.getString(2)).isEqualTo(expectedServerUuid);
            assertThat(result.getString(3)).isEqualTo(baseSchema);
            assertThat(result.getString(4)).startsWith(username + "@");
        }
    }

    private String newSchema(String scenario) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String schema = schemaPrefix + scenario + "_" + suffix;
        if (schema.length() > 64 || !schema.matches("[a-z0-9_]+")) {
            throw new IllegalStateException("Generated schema name is unsafe.");
        }
        return schema;
    }

    private void createSchema(String schema) throws SQLException {
        assertIsolatedTarget();
        try (Connection connection = DriverManager.getConnection(baseUrl, username, password)) {
            execute(connection, "CREATE DATABASE `" + schema + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }
    }

    private void dropSchema(String schema) throws SQLException {
        assertIsolatedTarget();
        if (!schema.startsWith(schemaPrefix)) {
            throw new IllegalStateException("Refusing to drop a schema outside the run prefix.");
        }
        try (Connection connection = DriverManager.getConnection(baseUrl, username, password)) {
            execute(connection, "DROP DATABASE `" + schema + "`");
        }
    }

    private Connection connect(String schema) throws SQLException {
        return DriverManager.getConnection(databaseUrl(schema), username, password);
    }

    private String databaseUrl(String schema) {
        int query = baseUrl.indexOf('?');
        String prefix = query < 0 ? baseUrl : baseUrl.substring(0, query);
        String parameters = query < 0 ? "" : baseUrl.substring(query);
        return prefix.substring(0, prefix.lastIndexOf('/') + 1) + schema + parameters;
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static long scalar(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }

    private static String text(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getString(1);
        }
    }

    private static void assertSqlFails(Connection connection, String sql) {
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
