package edu.zju.approval.workflow.definition;

import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
@Import(PublishedWorkflowTemplateRepositoryIntegrationTests.QueryCounterConfiguration.class)
@Transactional
class PublishedWorkflowTemplateRepositoryIntegrationTests {
    private static final AtomicLong IDS = new AtomicLong(Instant.now().toEpochMilli() * 1000);

    @Autowired private PublishedWorkflowTemplateRepository repository;
    @Autowired private PublishedWorkflowTemplateAdapter adapter;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DefinitionQueryCounter queryCounter;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> required("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("app.persistence.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
    }

    @Test
    void readsAndAdaptsCompletePublishedVersionInFourStableQueries() {
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.13");
        assertThat(jdbc.queryForObject("SELECT version FROM flyway_schema_history "
                + "WHERE success = TRUE ORDER BY installed_rank DESC LIMIT 1", String.class)).isEqualTo("7");
        long template = nextId();
        long version = nextId();
        insertTemplate(template, "PUBLISHED");
        insertVersion(version, template, 1, "DRAFT", "SELECTED_DEPARTMENTS", false);
        jdbc.update("INSERT INTO workflow_template_version_departments "
                + "(template_version_id, department_id, scope_type) VALUES (?, 1, 'SELECTED_DEPARTMENTS')", version);
        insertField(nextId(), version, 2, "receipt", "ATTACHMENT", true);
        insertField(nextId(), version, 1, "amount", "DECIMAL", true);
        insertField(nextId(), version, 3, "note", "TEXT", false);
        insertNode(nextId(), version, 3, "Any approver", "ANY_ONE", "DIRECT_USER",
                "{\"schemaVersion\":1,\"type\":\"DIRECT_USER\",\"userId\":5}", null);
        insertNode(nextId(), version, 1, "Manager", "SINGLE", "DEPARTMENT_MANAGER",
                "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}", null);
        insertNode(nextId(), version, 2, "All approvers", "ALL", "DEPARTMENT_MANAGER",
                "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}",
                "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":1000}");
        finalizeVersion(version, "PUBLISHED");

        queryCounter.reset();
        var data = repository.findByVersionId(version).orElseThrow();

        assertThat(queryCounter.count()).isEqualTo(4);
        assertThat(data.nodes()).extracting(PublishedTemplateNodeRow::sequenceNo).containsExactly(1, 2, 3);
        assertThat(data.fields()).extracting(PublishedTemplateFieldRow::sequenceNo).containsExactly(1, 2, 3);
        var definition = adapter.adaptForNewSubmission(data, 1);
        assertThat(definition.nodes()).extracting(node -> node.approvalMode().name())
                .containsExactly("SINGLE", "ALL", "ANY_ONE");
        assertThat(definition.conditionFields()).containsOnlyKeys("amount");
        assertThat(definition.nodes().get(1).conditionRule()).isInstanceOf(JsonConditionRuleSource.class);
    }

    @Test
    void keepsVersionsIsolatedAndQueryCountIndependentOfNodeCount() {
        long template = nextId();
        long first = nextId();
        long second = nextId();
        insertTemplate(template, "PUBLISHED");
        insertVersion(first, template, 1, "DRAFT", "ALL_DEPARTMENTS", false);
        insertVersion(second, template, 2, "DRAFT", "ALL_DEPARTMENTS", false);
        insertTwoNodes(first, "V1");
        insertTwoNodes(second, "V2");
        insertNode(nextId(), second, 3, "V2 third", "SINGLE", "DEPARTMENT_MANAGER",
                dutyRule(), null);
        finalizeVersion(first, "PUBLISHED");
        finalizeVersion(second, "PUBLISHED");

        queryCounter.reset();
        var firstData = repository.findByVersionId(first).orElseThrow();
        assertThat(queryCounter.count()).isEqualTo(4);
        assertThat(firstData.nodes()).extracting(PublishedTemplateNodeRow::nodeName)
                .containsExactly("V1 first", "V1 second");

        queryCounter.reset();
        var secondData = repository.findByVersionId(second).orElseThrow();
        assertThat(queryCounter.count()).isEqualTo(4);
        assertThat(secondData.nodes()).hasSize(3);
        assertThat(adapter.adaptForNewSubmission(secondData, 2).nodes()).hasSize(3);
    }

    @Test
    void rejectsDraftNullScopeWrongDepartmentAndInvalidRuleWithoutWriting() {
        long draftTemplate = nextId();
        long draftVersion = nextId();
        insertTemplate(draftTemplate, "DRAFT");
        insertVersion(draftVersion, draftTemplate, 1, "DRAFT", null, false);
        var draft = repository.findByVersionId(draftVersion).orElseThrow();
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(draft, 1))
                .isInstanceOf(WorkflowDefinitionException.class);

        long disabledTemplate = nextId();
        long disabledVersion = nextId();
        insertTemplate(disabledTemplate, "DISABLED");
        insertVersion(disabledVersion, disabledTemplate, 1, "DRAFT", "ALL_DEPARTMENTS", false);
        insertTwoNodes(disabledVersion, "Disabled");
        finalizeVersion(disabledVersion, "DISABLED");
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(
                repository.findByVersionId(disabledVersion).orElseThrow(), 1))
                .isInstanceOf(WorkflowDefinitionException.class)
                .extracting(ex -> ((WorkflowDefinitionException) ex).reason())
                .isEqualTo(WorkflowDefinitionException.Reason.NOT_PUBLISHED);

        long nullScopeTemplate = nextId();
        long nullScopeVersion = nextId();
        insertTemplate(nullScopeTemplate, "PUBLISHED");
        insertVersion(nullScopeVersion, nullScopeTemplate, 1, "DRAFT", null, false);
        insertTwoNodes(nullScopeVersion, "Null scope");
        finalizeVersion(nullScopeVersion, "PUBLISHED");
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(
                repository.findByVersionId(nullScopeVersion).orElseThrow(), 1))
                .isInstanceOf(WorkflowDefinitionException.class)
                .extracting(ex -> ((WorkflowDefinitionException) ex).reason())
                .isEqualTo(WorkflowDefinitionException.Reason.INVALID_DEFINITION);

        long oneNodeTemplate = nextId();
        long oneNodeVersion = nextId();
        insertTemplate(oneNodeTemplate, "PUBLISHED");
        insertVersion(oneNodeVersion, oneNodeTemplate, 1, "DRAFT", "ALL_DEPARTMENTS", false);
        insertNode(nextId(), oneNodeVersion, 1, "Only", "SINGLE", "DEPARTMENT_MANAGER", dutyRule(), null);
        finalizeVersion(oneNodeVersion, "PUBLISHED");
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(
                repository.findByVersionId(oneNodeVersion).orElseThrow(), 1))
                .isInstanceOf(WorkflowDefinitionException.class);

        long badRuleTemplate = nextId();
        long badRuleVersion = nextId();
        insertTemplate(badRuleTemplate, "PUBLISHED");
        insertVersion(badRuleVersion, badRuleTemplate, 1, "DRAFT", "ALL_DEPARTMENTS", false);
        insertNode(nextId(), badRuleVersion, 1, "Bad rule", "SINGLE", "DEPARTMENT_MANAGER",
                "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\",\"extra\":true}", null);
        insertNode(nextId(), badRuleVersion, 2, "Good rule", "SINGLE", "DEPARTMENT_MANAGER", dutyRule(), null);
        finalizeVersion(badRuleVersion, "PUBLISHED");
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(
                repository.findByVersionId(badRuleVersion).orElseThrow(), 1))
                .isInstanceOf(WorkflowDefinitionException.class)
                .extracting(ex -> ((WorkflowDefinitionException) ex).reason())
                .isEqualTo(WorkflowDefinitionException.Reason.INVALID_APPROVER_RULE);

        long template = nextId();
        long version = nextId();
        insertTemplate(template, "PUBLISHED");
        insertVersion(version, template, 1, "DRAFT", "SELECTED_DEPARTMENTS", false);
        jdbc.update("INSERT INTO workflow_template_version_departments "
                + "(template_version_id, department_id, scope_type) VALUES (?, 1, 'SELECTED_DEPARTMENTS')", version);
        insertTwoNodes(version, "Selected");
        finalizeVersion(version, "PUBLISHED");
        var selected = repository.findByVersionId(version).orElseThrow();
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(selected, 2))
                .isInstanceOf(WorkflowDefinitionException.class)
                .extracting(ex -> ((WorkflowDefinitionException) ex).reason())
                .isEqualTo(WorkflowDefinitionException.Reason.DEPARTMENT_NOT_APPLICABLE);

        Integer before = jdbc.queryForObject("SELECT COUNT(*) FROM template_nodes WHERE template_version_id = ?",
                Integer.class, version);
        assertThatThrownBy(() -> adapter.adaptForNewSubmission(selected, 2))
                .isInstanceOf(WorkflowDefinitionException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM template_nodes WHERE template_version_id = ?",
                Integer.class, version)).isEqualTo(before);
    }

    @Test
    void missingVersionUsesOneQueryAndDoesNotInventAnEmptyDefinition() {
        queryCounter.reset();
        assertThat(repository.findByVersionId(nextId())).isEmpty();
        assertThat(queryCounter.count()).isEqualTo(1);
    }

    private void insertTemplate(long id, String status) {
        jdbc.update("INSERT INTO workflow_templates "
                + "(id, template_key, name, description, status, created_by) VALUES (?, ?, '5B template', NULL, ?, 1)",
                id, "5B_" + id, status);
    }

    private void insertVersion(long id, long template, int versionNo, String status, String scope,
                               boolean published) {
        jdbc.update("INSERT INTO workflow_template_versions "
                        + "(id, template_id, version_no, status, department_scope, published_at, created_by) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 1)", id, template, versionNo, status, scope,
                published ? java.sql.Timestamp.valueOf("2026-11-30 00:00:00") : null);
    }

    private void insertField(long id, long version, int sequence, String key, String type, boolean required) {
        jdbc.update("INSERT INTO template_fields "
                        + "(id, template_version_id, field_key, label, data_type, required, sequence_no) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)", id, version, key, key, type, required, sequence);
    }

    private void finalizeVersion(long version, String status) {
        jdbc.update("UPDATE workflow_template_versions SET status=?, "
                + "published_at=TIMESTAMP('2026-11-30 00:00:00') WHERE id=?", status, version);
    }

    private void insertTwoNodes(long version, String prefix) {
        insertNode(nextId(), version, 1, prefix + " first", "SINGLE", "DEPARTMENT_MANAGER", dutyRule(), null);
        insertNode(nextId(), version, 2, prefix + " second", "SINGLE", "DEPARTMENT_MANAGER", dutyRule(), null);
    }

    private void insertNode(long id, long version, int sequence, String name, String mode, String duty,
                            String assigneeRule, String conditionRule) {
        jdbc.update("INSERT INTO template_nodes "
                        + "(id, template_version_id, sequence_no, node_name, approval_mode, duty_key, "
                        + "assignee_rule, condition_rule) VALUES (?, ?, ?, ?, ?, ?, CAST(? AS JSON), CAST(? AS JSON))",
                id, version, sequence, name, mode, duty, assigneeRule, conditionRule);
    }

    private static String dutyRule() {
        return "{\"schemaVersion\":1,\"type\":\"APPLICANT_DEPARTMENT_DUTY\"}";
    }

    private static long nextId() {
        return IDS.incrementAndGet();
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required");
        }
        return value;
    }

    @TestConfiguration
    static class QueryCounterConfiguration {
        @Bean DefinitionQueryCounter definitionQueryCounter() {
            return new DefinitionQueryCounter();
        }
    }

    @Intercepts(@Signature(type = Executor.class, method = "query",
            args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}))
    static class DefinitionQueryCounter implements Interceptor {
        private static final String PREFIX = PublishedWorkflowTemplateMapper.class.getName() + ".";
        private final AtomicInteger count = new AtomicInteger();

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            var statement = (MappedStatement) invocation.getArgs()[0];
            if (statement.getId().startsWith(PREFIX)) {
                count.incrementAndGet();
            }
            return invocation.proceed();
        }

        void reset() { count.set(0); }
        int count() { return count.get(); }
    }
}
