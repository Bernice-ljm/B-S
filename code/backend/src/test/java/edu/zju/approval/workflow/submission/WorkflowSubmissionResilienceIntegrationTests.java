package edu.zju.approval.workflow.submission;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
class WorkflowSubmissionResilienceIntegrationTests {
    private static final AtomicInteger SEQUENCE = new AtomicInteger();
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
    void everySubmissionWriteFailureRollsBackTheWholeSubmission() {
        List<FailurePoint> points = List.of(
                new FailurePoint("instance", "BEFORE INSERT ON workflow_instances FOR EACH ROW"),
                new FailurePoint("node", "BEFORE INSERT ON workflow_instance_nodes FOR EACH ROW"),
                new FailurePoint("assignee", "BEFORE INSERT ON workflow_node_assignees FOR EACH ROW"),
                new FailurePoint("task", "BEFORE INSERT ON workflow_node_tasks FOR EACH ROW"),
                new FailurePoint("application", "BEFORE UPDATE ON applications FOR EACH ROW"),
                new FailurePoint("idempotency", "BEFORE UPDATE ON idempotency_records FOR EACH ROW"),
                new FailurePoint("log", "BEFORE INSERT ON approval_logs FOR EACH ROW"));
        for (FailurePoint point : points) {
            long applicationId = draft();
            String trigger = "trg_3b3_" + point.name() + "_" + SEQUENCE.incrementAndGet();
            jdbc.execute("CREATE TRIGGER " + trigger + " " + point.target()
                    + " SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='3B3 injected write failure'");
            try {
                assertThatThrownBy(() -> service.submit(2L,
                        new SubmitApplicationCommand(applicationId, 0, "fault-" + applicationId)))
                        .hasRootCauseMessage("3B3 injected write failure");
            } finally {
                jdbc.execute("DROP TRIGGER " + trigger);
            }
            assertThat(jdbc.queryForObject("SELECT status FROM applications WHERE id=?",
                    String.class, applicationId)).isEqualTo("DRAFT");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_instances WHERE application_id=?",
                    Integer.class, applicationId)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records WHERE resource_id=? "
                    + "AND operation='SUBMIT_APPLICATION'", Integer.class, applicationId)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM approval_logs WHERE application_id=?",
                    Integer.class, applicationId)).isZero();
        }
    }

    @Test
    void differentApplicationsSubmitConcurrentlyWithoutCrossLinking() throws Exception {
        long firstId = draft();
        long secondId = draft();
        var start = new CountDownLatch(1);
        var done = new CountDownLatch(2);
        var first = new AtomicReference<SubmitApplicationResult>();
        var second = new AtomicReference<SubmitApplicationResult>();
        var failure = new AtomicReference<Throwable>();
        Thread one = Thread.ofVirtual().start(() -> submitAfterStart(firstId, start, done, first, failure));
        Thread two = Thread.ofVirtual().start(() -> submitAfterStart(secondId, start, done, second, failure));
        start.countDown();
        assertThat(done.await(15, TimeUnit.SECONDS)).isTrue();
        one.join(1000); two.join(1000);
        assertThat(failure.get()).isNull();
        assertThat(first.get().applicationId()).isEqualTo(firstId);
        assertThat(second.get().applicationId()).isEqualTo(secondId);
        assertThat(first.get().workflowInstanceId()).isNotEqualTo(second.get().workflowInstanceId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_instances WHERE application_id IN (?,?)",
                Integer.class, firstId, secondId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_instance_nodes n JOIN workflow_instances i "
                + "ON i.id=n.instance_id WHERE i.application_id IN (?,?)", Integer.class, firstId, secondId))
                .isEqualTo(4);
    }

    private void submitAfterStart(long applicationId, CountDownLatch start, CountDownLatch done,
                                  AtomicReference<SubmitApplicationResult> result,
                                  AtomicReference<Throwable> failure) {
        try {
            start.await(5, TimeUnit.SECONDS);
            result.set(service.submit(2L,
                    new SubmitApplicationCommand(applicationId, 0, "parallel-" + applicationId)));
        } catch (Throwable ex) {
            failure.compareAndSet(null, ex);
        } finally {
            done.countDown();
        }
    }

    private long draft() {
        long id = 9_000_000L + Instant.now().toEpochMilli() * 100 + SEQUENCE.incrementAndGet();
        jdbc.update("INSERT INTO applications (id, application_no, application_type, applicant_id, department_id, "
                        + "title, total_amount_minor, status) VALUES (?, ?, 'PROCUREMENT', 2, 1, '3B3 fault', 1000, 'DRAFT')",
                id, "RB-" + id);
        jdbc.update("INSERT INTO procurement_details (application_id, reason, expected_date, budget_minor, "
                        + "single_source, single_source_reason) VALUES (?, 'test', '2027-01-01', 1000, FALSE, NULL)", id);
        jdbc.update("INSERT INTO procurement_items (procurement_id, item_name, quantity, unit, unit_price_minor, "
                        + "line_total_minor, sequence_no) VALUES (?, 'one', 1, 'piece', 500, 500, 1), "
                        + "(?, 'two', 1, 'piece', 500, 500, 2)", id, id);
        long quote = Math.multiplyExact(id, 10L);
        jdbc.update("INSERT INTO procurement_quotes (id, procurement_id, supplier_name, quote_total_minor, quoted_at, "
                        + "is_selected, selection_reason, purchase_url) VALUES "
                        + "(?, ?, 'one', 1000, '2026-12-01', TRUE, 'best', 'https://example.test/one'), "
                        + "(?, ?, 'two', 1100, '2026-12-01', FALSE, NULL, 'https://example.test/two')",
                quote, id, quote + 1, id);
        jdbc.update("UPDATE procurement_details SET chosen_quote_id=? WHERE application_id=?", quote, id);
        bindQuoteScreenshots(id, quote);
        return id;
    }

    private void bindQuoteScreenshots(long applicationId, long firstQuoteId) {
        jdbc.update("INSERT INTO attachments (id, uploader_id, storage_key, original_name, mime_type, size_bytes, sha256) "
                        + "VALUES (?, 2, ?, 'quote-one.png', 'image/png', 128, REPEAT('1', 64)), "
                        + "(?, 2, ?, 'quote-two.png', 'image/png', 128, REPEAT('2', 64))",
                firstQuoteId, "resilience/quote/" + firstQuoteId,
                firstQuoteId + 1, "resilience/quote/" + (firstQuoteId + 1));
        jdbc.update("INSERT INTO attachment_binds (application_id, attachment_id, purpose, quote_id) "
                        + "VALUES (?, ?, 'QUOTE', ?), (?, ?, 'QUOTE', ?)",
                applicationId, firstQuoteId, firstQuoteId,
                applicationId, firstQuoteId + 1, firstQuoteId + 1);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }

    private record FailurePoint(String name, String target) { }
}
