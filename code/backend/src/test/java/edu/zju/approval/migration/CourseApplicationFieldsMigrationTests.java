package edu.zju.approval.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
class CourseApplicationFieldsMigrationTests {

    private final String baseUrl = requiredEnvironment("STAGE2A_TEST_DB_URL");
    private final String username = requiredEnvironment("STAGE2A_TEST_DB_USERNAME");
    private final String password = requiredEnvironment("STAGE2A_TEST_DB_PASSWORD");

    @Test
    void emptySchemaMigratesToV4AndExposesTheExpectedStructure() throws Exception {
        String schema = newSchemaName("v4_structure");
        createSchema(schema);
        try {
            Flyway flyway = flyway(schema, "4");
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(4);
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("4");
            assertThatCode(flyway::validate).doesNotThrowAnyException();
            assertThat(flyway.migrate().migrationsExecuted).isZero();

            try (Connection connection = connect(schema)) {
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.columns
                        WHERE table_schema = DATABASE()
                          AND is_nullable = 'YES'
                          AND (
                            (table_name = 'applications' AND column_name = 'remarks'
                              AND column_type = 'varchar(2000)')
                            OR (table_name = 'procurement_details'
                              AND column_name = 'single_source' AND data_type = 'tinyint')
                            OR (table_name = 'procurement_details'
                              AND column_name = 'single_source_reason'
                              AND column_type = 'varchar(1000)')
                            OR (table_name = 'procurement_quotes'
                              AND column_name = 'purchase_url' AND column_type = 'varchar(2048)')
                            OR (table_name = 'travel_details'
                              AND column_name = 'transport_mode' AND column_type = 'varchar(32)')
                            OR (table_name = 'travel_details'
                              AND column_name = 'transport_mode_note' AND column_type = 'varchar(200)')
                            OR (table_name = 'item_receipts'
                              AND column_name = 'receipt_no' AND column_type = 'varchar(128)')
                            OR (table_name = 'workflow_templates'
                              AND column_name = 'description' AND column_type = 'varchar(1000)')
                            OR (table_name = 'workflow_template_versions'
                              AND column_name = 'department_scope' AND column_type = 'varchar(24)')
                          )
                        """)).isEqualTo(9L);
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.tables
                        WHERE table_schema = DATABASE()
                          AND table_name IN (
                            'travel_companions',
                            'workflow_template_version_departments',
                            'application_field_attachments'
                          )
                          AND engine = 'InnoDB'
                          AND table_collation = 'utf8mb4_0900_ai_ci'
                        """)).isEqualTo(3L);
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.referential_constraints
                        WHERE constraint_schema = DATABASE()
                          AND constraint_name IN (
                            'fk_field_attachment_value', 'fk_field_attachment_bind'
                          )
                          AND delete_rule = 'CASCADE'
                        """)).isEqualTo(2L);
                assertThat(scalar(connection, """
                        SELECT COUNT(DISTINCT index_name)
                        FROM information_schema.statistics
                        WHERE table_schema = DATABASE()
                          AND index_name IN (
                            'uk_template_version_id_scope',
                            'idx_version_department_department',
                            'uk_travel_companion_sequence',
                            'uk_travel_companion_user',
                            'uk_field_attachment_sequence',
                            'uk_application_field_attachment'
                          )
                        """)).isEqualTo(6L);
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.referential_constraints
                        WHERE constraint_schema = DATABASE()
                          AND constraint_name IN (
                            'fk_version_department_scope',
                            'fk_version_department_department',
                            'fk_travel_companion_travel',
                            'fk_travel_companion_user',
                            'fk_field_attachment_value',
                            'fk_field_attachment_bind'
                          )
                        """)).isEqualTo(6L);
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.key_column_usage
                        WHERE constraint_schema = DATABASE()
                          AND referenced_table_name IS NOT NULL
                          AND constraint_name IN (
                            'fk_version_department_scope',
                            'fk_version_department_department',
                            'fk_travel_companion_travel',
                            'fk_travel_companion_user',
                            'fk_field_attachment_value',
                            'fk_field_attachment_bind'
                          )
                        """)).isEqualTo(9L);
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.check_constraints
                        WHERE constraint_schema = DATABASE()
                          AND constraint_name IN (
                            'ck_procurement_single_source',
                            'ck_quote_purchase_url',
                            'ck_travel_transport',
                            'ck_receipt_no',
                            'ck_template_version_department_scope',
                            'ck_template_field_type_v4',
                            'ck_version_department_scope',
                            'ck_travel_companion_sequence',
                            'ck_travel_companion_name',
                            'ck_travel_companion_identity',
                            'ck_field_attachment_sequence'
                          )
                        """)).isEqualTo(11L);
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.table_constraints
                        WHERE constraint_schema = DATABASE()
                          AND constraint_name = 'ck_template_field_type'
                        """)).isZero();
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.check_constraints
                        WHERE constraint_schema = DATABASE()
                          AND constraint_name = 'ck_template_field_type_v4'
                          AND check_clause LIKE '%ATTACHMENT%'
                        """)).isEqualTo(1L);
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void existingV3SchemaUpgradesWithoutInventingValues() throws Exception {
        String schema = newSchemaName("v4_upgrade");
        createSchema(schema);
        try {
            Flyway v3 = flyway(schema, "3");
            v3.migrate();
            try (Connection connection = connect(schema)) {
                insertDepartmentAndUser(connection, 9101, 9101);
                execute(connection, """
                        INSERT INTO workflow_templates
                            (id, template_key, name, status, created_by)
                        VALUES (9101, 'V4-UPGRADE', 'Upgrade template', 'DRAFT', 9101)
                        """);
                execute(connection, """
                        INSERT INTO workflow_template_versions
                            (id, template_id, version_no, status, created_by)
                        VALUES (9101, 9101, 1, 'DRAFT', 9101)
                        """);
                execute(connection, """
                        INSERT INTO template_fields
                            (id, template_version_id, field_key, label, data_type, sequence_no)
                        VALUES (9101, 9101, 'legacy_text', 'Legacy text', 'TEXT', 1)
                        """);
                execute(connection, """
                        INSERT INTO applications
                            (id, application_no, application_type, applicant_id,
                             department_id, title, template_version_id)
                        VALUES (9101, 'V4-UPGRADE-APP', 'CUSTOM', 9101,
                                9101, 'Legacy draft', 9101)
                        """);
            }

            Flyway v4 = flyway(schema, "4");
            assertThat(v4.migrate().migrationsExecuted).isEqualTo(1);
            assertThatCode(v4::validate).doesNotThrowAnyException();
            try (Connection connection = connect(schema)) {
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM applications
                        WHERE id = 9101 AND remarks IS NULL
                        """)).isEqualTo(1L);
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM workflow_template_versions
                        WHERE id = 9101 AND department_scope IS NULL
                        """)).isEqualTo(1L);
                execute(connection, """
                        INSERT INTO template_fields
                            (id, template_version_id, field_key, label, data_type, sequence_no)
                        VALUES (9102, 9101, 'attachment', 'Attachment', 'ATTACHMENT', 2)
                        """);
                assertSqlFails(connection, """
                        INSERT INTO template_fields
                            (id, template_version_id, field_key, label, data_type, sequence_no)
                        VALUES (9103, 9101, 'invalid', 'Invalid', 'BINARY', 3)
                        """);
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void v4ChecksForeignKeysAndUniqueKeysAreEnforced() throws Exception {
        String schema = newSchemaName("v4_constraints");
        createSchema(schema);
        try {
            flyway(schema, null).migrate();
            try (Connection connection = connect(schema)) {
                insertV4Fixture(connection);

                assertSqlFails(connection, """
                        UPDATE procurement_details
                        SET single_source = TRUE, single_source_reason = '   '
                        WHERE application_id = 9401
                        """);
                assertSqlFails(connection, """
                        UPDATE procurement_details
                        SET single_source = FALSE, single_source_reason = 'not allowed'
                        WHERE application_id = 9401
                        """);
                execute(connection, """
                        UPDATE procurement_details
                        SET single_source = TRUE, single_source_reason = 'Only qualified supplier'
                        WHERE application_id = 9401
                        """);
                assertSqlFails(connection, """
                        UPDATE procurement_quotes SET purchase_url = '   ' WHERE id = 9401
                        """);
                execute(connection, "UPDATE procurement_quotes SET purchase_url = NULL WHERE id = 9401");
                execute(connection, """
                        UPDATE procurement_quotes
                        SET purchase_url = 'https://supplier.example/quote/9401'
                        WHERE id = 9401
                        """);

                assertSqlFails(connection, """
                        UPDATE travel_details SET transport_mode = 'SHIP' WHERE application_id = 9201
                        """);
                assertSqlFails(connection, """
                        UPDATE travel_details
                        SET transport_mode = 'OTHER', transport_mode_note = '  '
                        WHERE application_id = 9201
                        """);
                assertSqlFails(connection, """
                        UPDATE travel_details
                        SET transport_mode = 'RAIL', transport_mode_note = 'express'
                        WHERE application_id = 9201
                        """);
                execute(connection, """
                        UPDATE travel_details
                        SET transport_mode = 'OTHER', transport_mode_note = 'Bicycle'
                        WHERE application_id = 9201
                        """);
                execute(connection, """
                        UPDATE travel_details
                        SET transport_mode = NULL, transport_mode_note = NULL
                        WHERE application_id = 9201
                        """);

                assertSqlFails(connection, """
                        UPDATE item_receipts SET receipt_no = '   '
                        WHERE expense_item_id = 9301 AND attachment_id = 9301
                        """);
                execute(connection, """
                        UPDATE item_receipts SET receipt_no = 'R-9301'
                        WHERE expense_item_id = 9301 AND attachment_id = 9301
                        """);

                assertSqlFails(connection, """
                        UPDATE workflow_template_versions
                        SET department_scope = 'DEPARTMENT_TREE'
                        WHERE id = 9103
                        """);

                execute(connection, """
                        INSERT INTO travel_companions
                            (id, travel_application_id, sequence_no,
                             companion_type, companion_name)
                        VALUES
                            (9201, 9201, 1, 'TEXT', 'Guest One'),
                            (9202, 9201, 2, 'TEXT', 'Guest Two')
                        """);
                execute(connection, """
                        INSERT INTO travel_companions
                            (id, travel_application_id, sequence_no,
                             companion_type, companion_user_id, companion_name)
                        VALUES (9203, 9201, 3, 'SYSTEM_USER', 9102, 'User Two')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO travel_companions
                            (travel_application_id, sequence_no,
                             companion_type, companion_name)
                        VALUES (9201, 3, 'TEXT', 'Duplicate sequence')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO travel_companions
                            (travel_application_id, sequence_no,
                             companion_type, companion_user_id, companion_name)
                        VALUES (9201, 4, 'SYSTEM_USER', 9102, 'Duplicate user')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO travel_companions
                            (travel_application_id, sequence_no,
                             companion_type, companion_name)
                        VALUES (9201, 4, 'SYSTEM_USER', 'Missing user')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO travel_companions
                            (travel_application_id, sequence_no,
                             companion_type, companion_user_id, companion_name)
                        VALUES (9201, 4, 'TEXT', 9101, 'Unexpected user')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO travel_companions
                            (travel_application_id, sequence_no,
                             companion_type, companion_name)
                        VALUES (9201, 4, 'UNKNOWN', 'Unknown')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO travel_companions
                            (travel_application_id, sequence_no,
                             companion_type, companion_name)
                        VALUES (9201, 0, 'TEXT', 'Bad sequence')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO travel_companions
                            (travel_application_id, sequence_no,
                             companion_type, companion_name)
                        VALUES (9201, 4, 'TEXT', '   ')
                        """);

                execute(connection, """
                        INSERT INTO workflow_template_version_departments
                            (template_version_id, department_id, scope_type)
                        VALUES (9101, 9101, 'SELECTED_DEPARTMENTS')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_template_version_departments
                            (template_version_id, department_id, scope_type)
                        VALUES (9102, 9101, 'SELECTED_DEPARTMENTS')
                        """);
                assertSqlFails(connection, """
                        INSERT INTO workflow_template_version_departments
                            (template_version_id, department_id, scope_type)
                        VALUES (9101, 999999, 'SELECTED_DEPARTMENTS')
                        """);

                execute(connection, """
                        INSERT INTO application_field_attachments
                            (application_id, template_field_id, attachment_id, sequence_no)
                        VALUES (9101, 9101, 9101, 1)
                        """);
                assertSqlFails(connection, """
                        INSERT INTO application_field_attachments
                            (application_id, template_field_id, attachment_id, sequence_no)
                        VALUES (9101, 9101, 9102, 1)
                        """);
                assertSqlFails(connection, """
                        INSERT INTO application_field_attachments
                            (application_id, template_field_id, attachment_id, sequence_no)
                        VALUES (9101, 9102, 9101, 1)
                        """);
                assertSqlFails(connection, """
                        INSERT INTO application_field_attachments
                            (application_id, template_field_id, attachment_id, sequence_no)
                        VALUES (9101, 9103, 9102, 2)
                        """);
                assertSqlFails(connection, """
                        INSERT INTO application_field_attachments
                            (application_id, template_field_id, attachment_id, sequence_no)
                        VALUES (9101, 9101, 9104, 2)
                        """);
                assertSqlFails(connection, """
                        INSERT INTO application_field_attachments
                            (application_id, template_field_id, attachment_id, sequence_no)
                        VALUES (9101, 9101, 9102, 0)
                        """);
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void dynamicAttachmentCascadesAreDeterministicAndHistoryReferencesRestrictDeletion() throws Exception {
        String schema = newSchemaName("v4_cascade");
        createSchema(schema);
        try {
            flyway(schema, null).migrate();
            try (Connection connection = connect(schema)) {
                insertV4Fixture(connection);
                execute(connection, """
                        INSERT INTO workflow_template_version_departments
                            (template_version_id, department_id, scope_type)
                        VALUES (9101, 9101, 'SELECTED_DEPARTMENTS')
                        """);
                execute(connection, """
                        INSERT INTO application_field_attachments
                            (application_id, template_field_id, attachment_id, sequence_no)
                        VALUES (9101, 9101, 9101, 1)
                        """);

                assertSqlFails(connection, "DELETE FROM attachments WHERE id = 9101");
                assertSqlFails(connection, "DELETE FROM template_fields WHERE id = 9101");
                assertSqlFails(connection, "DELETE FROM departments WHERE id = 9101");

                execute(connection, """
                        DELETE FROM application_field_values
                        WHERE application_id = 9101 AND template_field_id = 9101
                        """);
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM application_field_attachments WHERE application_id = 9101"))
                        .isZero();

                insertAttachmentAnchor(connection, 9101, 9101, 9101);
                execute(connection, """
                        INSERT INTO application_field_attachments
                            (application_id, template_field_id, attachment_id, sequence_no)
                        VALUES (9101, 9101, 9101, 1)
                        """);
                execute(connection, """
                        DELETE FROM attachment_binds
                        WHERE application_id = 9101 AND attachment_id = 9101
                        """);
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM application_field_attachments WHERE application_id = 9101"))
                        .isZero();

                execute(connection, """
                        INSERT INTO attachment_binds (application_id, attachment_id, purpose)
                        VALUES (9101, 9101, 'APPLICATION')
                        """);
                execute(connection, """
                        INSERT INTO application_field_attachments
                            (application_id, template_field_id, attachment_id, sequence_no)
                        VALUES (9101, 9101, 9101, 1)
                        """);
                execute(connection, "DELETE FROM applications WHERE id = 9101");
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM application_field_attachments WHERE application_id = 9101"))
                        .isZero();
                assertThat(scalar(connection,
                        "SELECT COUNT(*) FROM attachments WHERE id = 9101"))
                        .isEqualTo(1L);
            }
        } finally {
            dropSchema(schema);
        }
    }

    @Test
    void partialV4ShapeFailsBeforeAnyAdditionalPersistentDdl() throws Exception {
        String schema = newSchemaName("v4_precheck");
        createSchema(schema);
        try {
            flyway(schema, "3").migrate();
            try (Connection connection = connect(schema)) {
                execute(connection, "ALTER TABLE applications ADD COLUMN remarks VARCHAR(2000) NULL");
            }

            assertThatThrownBy(() -> flyway(schema, null).migrate())
                    .hasMessageContaining("ck_v4_target_objects_absent");

            try (Connection connection = connect(schema)) {
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.columns
                        WHERE table_schema = DATABASE()
                          AND table_name = 'procurement_details'
                          AND column_name = 'single_source'
                        """)).isZero();
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM information_schema.tables
                        WHERE table_schema = DATABASE()
                          AND table_name IN (
                            'travel_companions',
                            'workflow_template_version_departments',
                            'application_field_attachments'
                          )
                        """)).isZero();
                assertThat(scalar(connection, """
                        SELECT COUNT(*) FROM flyway_schema_history
                        WHERE version = '4' AND success = 1
                        """)).isZero();
            }
        } finally {
            dropSchema(schema);
        }
    }

    private void insertV4Fixture(Connection connection) throws SQLException {
        insertDepartmentAndUser(connection, 9101, 9101);
        execute(connection, """
                INSERT INTO users
                    (id, department_id, username, full_name, email, password_hash, status)
                VALUES (9102, 9101, 'v4-user-9102', 'User Two',
                        'v4-user-9102@example.test', 'not-a-real-password', 'ACTIVE')
                """);
        execute(connection, """
                INSERT INTO workflow_templates
                    (id, template_key, name, status, created_by)
                VALUES (9101, 'V4-CONSTRAINTS', 'V4 template', 'DRAFT', 9101)
                """);
        execute(connection, """
                INSERT INTO workflow_template_versions
                    (id, template_id, version_no, status, department_scope, created_by)
                VALUES
                    (9101, 9101, 1, 'DRAFT', 'SELECTED_DEPARTMENTS', 9101),
                    (9102, 9101, 2, 'DRAFT', 'ALL_DEPARTMENTS', 9101),
                    (9103, 9101, 3, 'DRAFT', NULL, 9101)
                """);
        execute(connection, """
                INSERT INTO template_fields
                    (id, template_version_id, field_key, label, data_type, sequence_no)
                VALUES
                    (9101, 9101, 'file_a', 'File A', 'ATTACHMENT', 1),
                    (9102, 9101, 'file_b', 'File B', 'ATTACHMENT', 2),
                    (9103, 9101, 'file_c', 'File C', 'ATTACHMENT', 3)
                """);
        execute(connection, """
                INSERT INTO applications
                    (id, application_no, application_type, applicant_id,
                     department_id, title, template_version_id)
                VALUES
                    (9101, 'V4-CUSTOM-1', 'CUSTOM', 9101, 9101, 'Custom one', 9101),
                    (9102, 'V4-CUSTOM-2', 'CUSTOM', 9101, 9101, 'Custom two', 9101),
                    (9201, 'V4-TRAVEL-1', 'TRAVEL', 9101, 9101, 'Travel', NULL),
                    (9301, 'V4-REIMBURSE-1', 'REIMBURSEMENT', 9101, 9101, 'Reimburse', NULL),
                    (9401, 'V4-PROCURE-1', 'PROCUREMENT', 9101, 9101, 'Procure', NULL)
                """);
        execute(connection, """
                INSERT INTO application_field_values
                    (application_id, template_version_id, template_field_id, value_text)
                VALUES
                    (9101, 9101, 9101, NULL),
                    (9101, 9101, 9102, NULL),
                    (9102, 9101, 9103, NULL)
                """);
        execute(connection, """
                INSERT INTO travel_details
                    (application_id, purpose, origin, destination,
                     start_at, end_at, budget_minor, duration_days)
                VALUES (9201, 'Testing', 'Hangzhou', 'Shanghai',
                        '2026-12-01 08:00:00.000', '2026-12-02 18:00:00.000',
                        10000, 2)
                """);
        execute(connection, """
                INSERT INTO reimbursement_details
                    (application_id, explanation, budget_policy_snapshot)
                VALUES (9301, 'Testing', 'WARN_ONLY')
                """);
        execute(connection, """
                INSERT INTO expense_items
                    (id, reimbursement_id, expense_type, incurred_at,
                     amount_minor, purpose, sequence_no)
                VALUES (9301, 9301, 'TRANSPORT', '2026-11-01', 1000, 'Testing', 1)
                """);
        execute(connection, """
                INSERT INTO procurement_details
                    (application_id, reason, expected_date, budget_minor)
                VALUES (9401, 'Testing', '2026-12-15', 10000)
                """);
        execute(connection, """
                INSERT INTO procurement_quotes
                    (id, procurement_id, supplier_name, quote_total_minor, quoted_at)
                VALUES (9401, 9401, 'Supplier', 9000, '2026-11-20')
                """);
        execute(connection, """
                INSERT INTO attachments
                    (id, uploader_id, storage_key, original_name, mime_type, size_bytes, sha256)
                VALUES
                    (9101, 9101, 'v4/9101', 'a.pdf', 'application/pdf', 100,
                     'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa'),
                    (9102, 9101, 'v4/9102', 'b.pdf', 'application/pdf', 100,
                     'bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb'),
                    (9103, 9101, 'v4/9103', 'c.pdf', 'application/pdf', 100,
                     'cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc'),
                    (9104, 9101, 'v4/9104', 'd.pdf', 'application/pdf', 100,
                     'dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd'),
                    (9301, 9101, 'v4/9301', 'receipt.pdf', 'application/pdf', 100,
                     'eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee')
                """);
        execute(connection, """
                INSERT INTO attachment_binds (application_id, attachment_id, purpose)
                VALUES
                    (9101, 9101, 'APPLICATION'),
                    (9101, 9102, 'APPLICATION'),
                    (9101, 9103, 'APPLICATION'),
                    (9102, 9104, 'APPLICATION'),
                    (9301, 9301, 'APPLICATION')
                """);
        execute(connection, """
                INSERT INTO item_receipts (expense_item_id, attachment_id, reimbursement_id)
                VALUES (9301, 9301, 9301)
                """);
    }

    private void insertAttachmentAnchor(
            Connection connection,
            long applicationId,
            long templateFieldId,
            long templateVersionId
    ) throws SQLException {
        execute(connection, """
                INSERT INTO application_field_values
                    (application_id, template_version_id, template_field_id, value_text)
                VALUES (%d, %d, %d, NULL)
                """.formatted(applicationId, templateVersionId, templateFieldId));
    }

    private void insertDepartmentAndUser(Connection connection, long departmentId, long userId)
            throws SQLException {
        execute(connection, """
                INSERT INTO departments (id, department_code, name)
                VALUES (%d, 'V4-D-%d', 'V4 Department')
                """.formatted(departmentId, departmentId));
        execute(connection, """
                INSERT INTO users
                    (id, department_id, username, full_name, email, password_hash, status)
                VALUES (%d, %d, 'v4-user-%d', 'V4 User',
                        'v4-user-%d@example.test', 'not-a-real-password', 'ACTIVE')
                """.formatted(userId, departmentId, userId, userId));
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
