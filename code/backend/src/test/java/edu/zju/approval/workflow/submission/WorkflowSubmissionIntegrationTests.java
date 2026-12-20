package edu.zju.approval.workflow.submission;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
class WorkflowSubmissionIntegrationTests {
    private static final AtomicLong IDS = new AtomicLong(Instant.now().toEpochMilli() * 100);

    @Autowired private WorkflowSubmissionService service;
    @Autowired private JdbcTemplate jdbc;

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
    void submitsCompletePathWithOnlyTheFirstTaskAndStableIdempotentReplay() {
        long applicationId = draft();
        var command = new SubmitApplicationCommand(applicationId, 0, "submit-" + applicationId);

        SubmitApplicationResult first = service.submit(2L, command);
        SubmitApplicationResult replay = service.submit(2L, command);

        assertThat(replay).isEqualTo(first);
        assertThat(count("workflow_instances", "application_id", applicationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_instance_nodes n "
                + "JOIN workflow_instances i ON i.id=n.instance_id WHERE i.application_id=?", Integer.class,
                applicationId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_node_assignees a "
                + "JOIN workflow_instance_nodes n ON n.id=a.node_id "
                + "JOIN workflow_instances i ON i.id=n.instance_id WHERE i.application_id=?", Integer.class,
                applicationId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_node_tasks t "
                + "JOIN workflow_instance_nodes n ON n.id=t.node_id "
                + "JOIN workflow_instances i ON i.id=n.instance_id WHERE i.application_id=?", Integer.class,
                applicationId)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT n.status FROM workflow_instance_nodes n "
                + "JOIN workflow_instances i ON i.id=n.instance_id WHERE i.application_id=? "
                + "ORDER BY n.sequence_no", String.class, applicationId))
                .containsExactly("PENDING", "WAITING");
        assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id=?", String.class, applicationId))
                .isEqualTo("IN_APPROVAL");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM approval_logs WHERE application_id=?",
                Integer.class, applicationId)).isEqualTo(1);
    }

    @Test
    void duplicateInstanceFailureRollsBackTheNewIdempotencyRecordAndApplicationUpdate() {
        long applicationId = draft();
        jdbc.update("INSERT INTO workflow_instances (application_id, fixed_workflow_version_key, "
                        + "definition_snapshot, definition_snapshot_hash, definition_snapshot_state, status) "
                        + "VALUES (?, 'PREEXISTING', JSON_OBJECT('schemaVersion', 1), "
                        + "CONCAT('sha256:', REPEAT('a', 64)), 'READY', 'PENDING')", applicationId);
        String key = "rollback-" + applicationId;

        assertThatThrownBy(() -> service.submit(2L,
                new SubmitApplicationCommand(applicationId, 0, key)))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(count("workflow_instances", "application_id", applicationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records "
                + "WHERE actor_id=2 AND operation='SUBMIT_APPLICATION' AND idempotency_key=?",
                Integer.class, key)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id=?", String.class, applicationId))
                .isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_instance_nodes n "
                + "JOIN workflow_instances i ON i.id=n.instance_id WHERE i.application_id=?", Integer.class,
                applicationId)).isZero();
    }

    @Test
    void concurrentSameKeyReturnsOnePersistedSubmissionResult() throws Exception {
        long applicationId = draft();
        var command = new SubmitApplicationCommand(applicationId, 0, "race-" + applicationId);
        var start = new CountDownLatch(1);
        var done = new CountDownLatch(2);
        var first = new AtomicReference<SubmitApplicationResult>();
        var second = new AtomicReference<SubmitApplicationResult>();
        var failure = new AtomicReference<Throwable>();
        Thread one = Thread.ofVirtual().start(() -> submitAfterStart(command, start, done, first, failure));
        Thread two = Thread.ofVirtual().start(() -> submitAfterStart(command, start, done, second, failure));
        start.countDown();
        assertThat(done.await(15, TimeUnit.SECONDS)).isTrue();
        one.join(1000); two.join(1000);

        assertThat(failure.get()).isNull();
        assertThat(first.get()).isEqualTo(second.get());
        assertThat(count("workflow_instances", "application_id", applicationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records WHERE resource_id=? "
                + "AND operation='SUBMIT_APPLICATION'", Integer.class, applicationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_node_tasks t "
                + "JOIN workflow_instance_nodes n ON n.id=t.node_id "
                + "JOIN workflow_instances i ON i.id=n.instance_id WHERE i.application_id=?", Integer.class,
                applicationId)).isEqualTo(1);
    }

    private void submitAfterStart(SubmitApplicationCommand command, CountDownLatch start, CountDownLatch done,
                                  AtomicReference<SubmitApplicationResult> result,
                                  AtomicReference<Throwable> failure) {
        try {
            start.await(5, TimeUnit.SECONDS);
            result.set(service.submit(2L, command));
        } catch (Throwable ex) {
            failure.compareAndSet(null, ex);
        } finally {
            done.countDown();
        }
    }

    private long draft() {
        long id = IDS.incrementAndGet();
        jdbc.update("INSERT INTO applications (id, application_no, application_type, applicant_id, "
                        + "department_id, title, total_amount_minor, status) "
                        + "VALUES (?, ?, 'PROCUREMENT', 2, 1, 'submission test', 1000, 'DRAFT')",
                id, "SUB-" + id);
        jdbc.update("INSERT INTO procurement_details (application_id, reason, expected_date, budget_minor, "
                        + "single_source, single_source_reason) VALUES (?, 'test', '2027-01-01', 1000, FALSE, NULL)",
                id);
        jdbc.update("INSERT INTO procurement_items (procurement_id, item_name, quantity, unit, unit_price_minor, "
                        + "line_total_minor, sequence_no) VALUES "
                        + "(?, 'item one', 1, 'piece', 500, 500, 1), "
                        + "(?, 'item two', 1, 'piece', 500, 500, 2)", id, id);
        long firstQuote = Math.multiplyExact(id, 10L);
        jdbc.update("INSERT INTO procurement_quotes (id, procurement_id, supplier_name, quote_total_minor, quoted_at, "
                        + "is_selected, selection_reason, purchase_url) VALUES "
                        + "(?, ?, 'supplier one', 1000, '2026-12-01', TRUE, 'best', 'https://example.test/one'), "
                        + "(?, ?, 'supplier two', 1100, '2026-12-01', FALSE, NULL, 'https://example.test/two')",
                firstQuote, id, firstQuote + 1, id);
        jdbc.update("UPDATE procurement_details SET chosen_quote_id=? WHERE application_id=?", firstQuote, id);
        bindQuoteScreenshots(id, firstQuote);
        return id;
    }

    private void bindQuoteScreenshots(long applicationId, long firstQuoteId) {
        jdbc.update("INSERT INTO attachments (id, uploader_id, storage_key, original_name, mime_type, size_bytes, sha256) "
                        + "VALUES (?, 2, ?, 'quote-one.png', 'image/png', 128, REPEAT('1', 64)), "
                        + "(?, 2, ?, 'quote-two.png', 'image/png', 128, REPEAT('2', 64))",
                firstQuoteId, "submission/quote/" + firstQuoteId,
                firstQuoteId + 1, "submission/quote/" + (firstQuoteId + 1));
        jdbc.update("INSERT INTO attachment_binds (application_id, attachment_id, purpose, quote_id) "
                        + "VALUES (?, ?, 'QUOTE', ?), (?, ?, 'QUOTE', ?)",
                applicationId, firstQuoteId, firstQuoteId,
                applicationId, firstQuoteId + 1, firstQuoteId + 1);
    }

    private int count(String table, String column, long value) {
        if (!table.equals("workflow_instances") || !column.equals("application_id")) {
            throw new IllegalArgumentException("unsupported count target");
        }
        return jdbc.queryForObject("SELECT COUNT(*) FROM workflow_instances WHERE application_id=?",
                Integer.class, value);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}
