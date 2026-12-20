package edu.zju.approval.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "BONUS_MIGRATION_DB_URL", matches = ".+")
class BonusV10MigrationTests {
    private final String baseUrl = required("BONUS_MIGRATION_DB_URL");
    private final String username = required("BONUS_MIGRATION_DB_USERNAME");
    private final String password = required("BONUS_MIGRATION_DB_PASSWORD");

    @Test
    void v8DatabaseUpgradesDirectlyToV10WithoutV9AndPreservesExistingData() throws Exception {
        String schema = "it_bonus_v10_" + UUID.randomUUID().toString().replace("-", "");
        create(schema);
        try {
            Flyway v8 = flyway(schema, "8");
            assertThat(v8.migrate().migrationsExecuted).isEqualTo(8);
            try (Connection connection = connect(schema)) {
                connection.createStatement().executeUpdate("""
                        INSERT INTO departments(department_code,name,status)
                        VALUES('V10-UPGRADE-PROBE','V10 upgrade preservation probe','ACTIVE')
                        """);
            }

            Flyway v10 = flyway(schema, "10");
            assertThat(v10.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(v10.info().current().getVersion().getVersion()).isEqualTo("10");

            try (Connection connection = connect(schema)) {
                assertThat(scalar(connection, "SELECT COUNT(*) FROM flyway_schema_history WHERE success=1"))
                        .isEqualTo(9);
                assertThat(scalar(connection, "SELECT COUNT(*) FROM flyway_schema_history WHERE version='9'"))
                        .isZero();
                assertThat(scalar(connection, "SELECT COUNT(*) FROM flyway_schema_history WHERE version='10' AND success=1"))
                        .isEqualTo(1);
                assertThat(scalar(connection, "SELECT COUNT(*) FROM departments WHERE department_code='V10-UPGRADE-PROBE'"))
                        .isEqualTo(1);
                assertThat(scalar(connection, "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='applications' AND column_name='copied_from_application_id'"))
                        .isEqualTo(1);
                assertThat(scalar(connection, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('approval_delegations','task_reminder_events','delegated_approval_audits','receipt_ocr_jobs')"))
                        .isEqualTo(4);
            }
        } finally {
            drop(schema);
        }
    }

    private Flyway flyway(String schema, String target) {
        return Flyway.configure()
                .dataSource(databaseUrl(schema), username, password)
                .locations("classpath:db/migration")
                .target(target)
                .cleanDisabled(true)
                .validateMigrationNaming(true)
                .load();
    }

    private void create(String schema) throws Exception {
        try (Connection connection = DriverManager.getConnection(baseUrl, username, password)) {
            connection.createStatement().execute("CREATE DATABASE `" + schema
                    + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }
    }

    private void drop(String schema) throws Exception {
        try (Connection connection = DriverManager.getConnection(baseUrl, username, password)) {
            connection.createStatement().execute("DROP DATABASE IF EXISTS `" + schema + "`");
        }
    }

    private Connection connect(String schema) throws Exception {
        return DriverManager.getConnection(databaseUrl(schema), username, password);
    }

    private String databaseUrl(String schema) {
        int query = baseUrl.indexOf('?');
        String path = query < 0 ? baseUrl : baseUrl.substring(0, query);
        String suffix = query < 0 ? "" : baseUrl.substring(query);
        return path.substring(0, path.lastIndexOf('/') + 1) + schema + suffix;
    }

    private long scalar(Connection connection, String sql) throws Exception {
        try (var result = connection.createStatement().executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required");
        }
        return value;
    }
}
