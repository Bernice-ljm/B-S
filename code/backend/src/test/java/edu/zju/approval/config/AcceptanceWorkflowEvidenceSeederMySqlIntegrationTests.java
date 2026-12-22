package edu.zju.approval.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("acceptance")
@TestPropertySource(properties = {
        "spring.autoconfigure.exclude=",
        "app.persistence.enabled=true",
        "app.acceptance-seed.enabled=true",
        "app.acceptance-seed.password=Acceptance-Test-123",
        "app.storage.attachment-root=${java.io.tmpdir}/enterprise-approval-acceptance-evidence-it"
})
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
class AcceptanceWorkflowEvidenceSeederMySqlIntegrationTests {

    @Autowired
    private AcceptanceDataSeeder seeder;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> required("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
    }

    @Test
    void createsPendingWorkAndRejectedHistoryExactlyOnce() {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM workflow_node_tasks task
                JOIN workflow_instance_nodes node ON node.id=task.node_id
                JOIN workflow_instances instance ON instance.id=node.instance_id
                JOIN applications application ON application.id=instance.application_id
                JOIN users assignee ON assignee.id=task.assignee_id
                WHERE application.application_no='ACC-7C-STAT-001'
                    AND assignee.username='manager.rd'
                    AND task.status='PENDING'
                    AND node.status='PENDING'
                    AND instance.status='PENDING'
                """, Integer.class)).isEqualTo(1);

        assertThat(jdbc.queryForList("""
                SELECT log.action
                FROM approval_logs log
                JOIN applications application ON application.id=log.application_id
                WHERE application.application_no='ACC-7C-STAT-003'
                ORDER BY log.created_at,log.id
                """, String.class)).containsExactly("SUBMIT", "REJECT");

        Integer instanceCount = count("workflow_instances", "ACC-7C-STAT-001");
        Integer historyCount = count("approval_logs", "ACC-7C-STAT-003");
        seeder.run(new DefaultApplicationArguments());
        assertThat(count("workflow_instances", "ACC-7C-STAT-001")).isEqualTo(instanceCount);
        assertThat(count("approval_logs", "ACC-7C-STAT-003")).isEqualTo(historyCount);
    }

    private Integer count(String table, String applicationNo) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table + " record " +
                        "JOIN applications application ON application.id=record.application_id " +
                        "WHERE application.application_no=?",
                Integer.class,
                applicationNo);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required");
        }
        return value;
    }
}
