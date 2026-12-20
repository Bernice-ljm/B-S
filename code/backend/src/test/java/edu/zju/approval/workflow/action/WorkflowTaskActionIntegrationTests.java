package edu.zju.approval.workflow.action;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.workflow.submission.SubmitApplicationCommand;
import edu.zju.approval.workflow.submission.SubmitApplicationResult;
import edu.zju.approval.workflow.submission.WorkflowSubmissionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.sql.Connection;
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
class WorkflowTaskActionIntegrationTests {
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Autowired private WorkflowSubmissionService submission;
    @Autowired private WorkflowTaskActionService actions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> required("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("app.persistence.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
        registry.add("spring.datasource.hikari.connection-init-sql",
                () -> "SET SESSION innodb_lock_wait_timeout=1");
    }

    @Test
    void approvesCurrentTaskActivatesFrozenNextAssigneeAndReplaysExactly() {
        SubmitApplicationResult submitted = submitDraft();
        var command = new ActOnTaskCommand(submitted.currentTaskId(), TaskAction.APPROVE,
                "department approved", "act-" + submitted.currentTaskId());

        ActOnTaskResult first = actions.act(3L, command);
        ActOnTaskResult replay = actions.act(3L, command);

        assertThat(replay).isEqualTo(first);
        assertThat(first.applicationStatus()).isEqualTo(ApplicationStatus.IN_APPROVAL);
        assertThat(first.nextTaskId()).isNotNull();
        assertThat(jdbc.queryForObject("SELECT assignee_id FROM workflow_node_tasks WHERE id=?",
                Long.class, first.nextTaskId())).isEqualTo(6L);
        assertThat(status("workflow_node_tasks", submitted.currentTaskId())).isEqualTo("APPROVED");
        assertThat(status("workflow_instance_nodes", submitted.currentNodeId())).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM approval_logs WHERE task_id=? AND action='APPROVE'",
                Integer.class, submitted.currentTaskId())).isEqualTo(1);
        assertThat(actions.pending(6L, 0, 20).items()).extracting("taskId").contains(first.nextTaskId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=6 "
                + "AND application_id=? AND notification_type='TASK_ASSIGNED'", Integer.class,
                submitted.applicationId())).isEqualTo(1);
        assertThat(actions.pending(3L, 0, 20).items()).extracting("taskId")
                .doesNotContain(submitted.currentTaskId());
    }

    @Test
    void finalApprovalCompletesWorkflowAndApplicationWithoutAnotherTask() {
        SubmitApplicationResult submitted = submitDraft();
        ActOnTaskResult first = actions.act(3L, new ActOnTaskCommand(submitted.currentTaskId(),
                TaskAction.APPROVE, null, "first-" + submitted.currentTaskId()));
        ActOnTaskResult completed = actions.act(6L, new ActOnTaskCommand(first.nextTaskId(),
                TaskAction.APPROVE, "finance approved", "final-" + first.nextTaskId()));

        assertThat(completed.applicationStatus()).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(completed.nextTaskId()).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM workflow_instances WHERE id=?",
                String.class, submitted.workflowInstanceId())).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT current_node_id FROM workflow_instances WHERE id=?",
                Long.class, submitted.workflowInstanceId())).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_node_tasks t JOIN workflow_instance_nodes n "
                + "ON n.id=t.node_id WHERE n.instance_id=?", Integer.class, submitted.workflowInstanceId()))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=2 "
                + "AND application_id=? AND notification_type='APPLICATION_APPROVED'", Integer.class,
                submitted.applicationId())).isEqualTo(1);
    }

    @Test
    void rejectionTerminatesWorkflowAndCancelsWaitingNodes() {
        SubmitApplicationResult submitted = submitDraft();
        ActOnTaskResult rejected = actions.act(3L, new ActOnTaskCommand(submitted.currentTaskId(),
                TaskAction.REJECT, "budget is incomplete", "reject-" + submitted.currentTaskId()));

        assertThat(rejected.applicationStatus()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(status("workflow_node_tasks", submitted.currentTaskId())).isEqualTo("REJECTED");
        assertThat(jdbc.queryForList("SELECT status FROM workflow_instance_nodes WHERE instance_id=? ORDER BY sequence_no",
                String.class, submitted.workflowInstanceId())).containsExactly("REJECTED", "CANCELLED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_node_tasks t JOIN workflow_instance_nodes n "
                + "ON n.id=t.node_id WHERE n.instance_id=?", Integer.class, submitted.workflowInstanceId()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=2 "
                + "AND application_id=? AND notification_type='APPLICATION_REJECTED'", Integer.class,
                submitted.applicationId())).isEqualTo(1);
    }

    @Test
    void rejectsWrongActorAndConflictingIdempotentCommandWithoutChangingState() {
        SubmitApplicationResult submitted = submitDraft();
        var command = new ActOnTaskCommand(submitted.currentTaskId(), TaskAction.APPROVE,
                "ok", "conflict-" + submitted.currentTaskId());
        assertThatThrownBy(() -> actions.act(6L, command))
                .isInstanceOfSatisfying(WorkflowTaskActionException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(WorkflowTaskActionException.Reason.ACTOR_NOT_ASSIGNEE));
        actions.act(3L, command);
        assertThatThrownBy(() -> actions.act(3L, new ActOnTaskCommand(submitted.currentTaskId(),
                TaskAction.APPROVE, "different", command.idempotencyKey())))
                .isInstanceOfSatisfying(WorkflowTaskActionException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(WorkflowTaskActionException.Reason.IDEMPOTENCY_CONFLICT));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM approval_logs WHERE task_id=? AND action='APPROVE'",
                Integer.class, submitted.currentTaskId())).isEqualTo(1);
    }

    @Test
    void concurrentDifferentKeysProduceOneActionOneLogAndOneNextTask() throws Exception {
        SubmitApplicationResult submitted = submitDraft();
        var start = new CountDownLatch(1);
        var done = new CountDownLatch(2);
        var successes = new AtomicInteger();
        var failure = new AtomicReference<Throwable>();
        Runnable first = () -> actAfterStart(submitted.currentTaskId(), "race-a-", start, done, successes, failure);
        Runnable second = () -> actAfterStart(submitted.currentTaskId(), "race-b-", start, done, successes, failure);
        Thread one = Thread.ofVirtual().start(first);
        Thread two = Thread.ofVirtual().start(second);
        start.countDown();
        assertThat(done.await(15, TimeUnit.SECONDS)).isTrue();
        one.join(1000); two.join(1000);

        assertThat(successes.get()).isEqualTo(1);
        assertThat(failure.get()).isInstanceOf(WorkflowTaskActionException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM approval_logs WHERE task_id=? AND action='APPROVE'",
                Integer.class, submitted.currentTaskId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workflow_node_tasks t JOIN workflow_instance_nodes n "
                + "ON n.id=t.node_id WHERE n.instance_id=?", Integer.class, submitted.workflowInstanceId()))
                .isEqualTo(2);
    }

    @Test
    void everyApprovalWriteFailureRollsBackTheWholeAction() {
        List<FailurePoint> points = List.of(
                new FailurePoint("task", "BEFORE UPDATE ON workflow_node_tasks FOR EACH ROW", false),
                new FailurePoint("current_node", "BEFORE UPDATE ON workflow_instance_nodes FOR EACH ROW", false),
                new FailurePoint("log", "BEFORE INSERT ON approval_logs FOR EACH ROW", false),
                new FailurePoint("next_task", "BEFORE INSERT ON workflow_node_tasks FOR EACH ROW", false),
                new FailurePoint("next_activation", "BEFORE UPDATE ON workflow_instance_nodes FOR EACH ROW "
                        + "BEGIN IF OLD.status='WAITING' AND NEW.status='PENDING' THEN ", false),
                new FailurePoint("application", "BEFORE UPDATE ON applications FOR EACH ROW", true),
                new FailurePoint("idempotency", "BEFORE UPDATE ON idempotency_records FOR EACH ROW", false));
        for (FailurePoint point : points) {
            SubmitApplicationResult submitted = submitDraft();
            long actorId = 3L;
            long taskId = submitted.currentTaskId();
            if (point.finalNode()) {
                ActOnTaskResult first = actions.act(3L, new ActOnTaskCommand(taskId, TaskAction.APPROVE,
                        "prepare final node", "prepare-" + taskId));
                actorId = 6L;
                taskId = first.nextTaskId();
            }
            WorkflowState before = state(submitted.applicationId(), submitted.workflowInstanceId());
            String trigger = "trg_3c_" + point.name() + "_" + SEQUENCE.incrementAndGet();
            String end = point.name().equals("next_activation") ? " END IF; END" : "";
            jdbc.execute("CREATE TRIGGER " + trigger + " " + point.target() + " "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='3C injected " + point.name() + " failure';" + end);
            long finalActorId = actorId;
            long finalTaskId = taskId;
            try {
                assertThatThrownBy(() -> actions.act(finalActorId, new ActOnTaskCommand(finalTaskId,
                        TaskAction.APPROVE, "rollback", "rollback-" + point.name() + "-" + finalTaskId)))
                        .hasRootCauseMessage("3C injected " + point.name() + " failure");
            } finally {
                jdbc.execute("DROP TRIGGER " + trigger);
            }
            assertThat(state(submitted.applicationId(), submitted.workflowInstanceId()))
                    .as("rollback at %s", point.name()).isEqualTo(before);
        }
    }

    @Test
    void lockTimeoutLeavesNoPartialActionAndRetrySucceedsAfterRelease() throws Exception {
        SubmitApplicationResult submitted = submitDraft();
        String key = "timeout-" + submitted.currentTaskId();
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (var statement = blocker.prepareStatement("SELECT id FROM applications WHERE id=? FOR UPDATE")) {
                statement.setLong(1, submitted.applicationId());
                statement.executeQuery().close();
            }
            assertThatThrownBy(() -> actions.act(3L, new ActOnTaskCommand(submitted.currentTaskId(),
                    TaskAction.APPROVE, "after timeout", key)))
                    .isInstanceOf(org.springframework.dao.CannotAcquireLockException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records WHERE resource_id=? "
                    + "AND operation='ACT_ON_TASK'", Integer.class, submitted.currentTaskId())).isZero();
            blocker.rollback();
        }
        ActOnTaskResult retried = actions.act(3L, new ActOnTaskCommand(submitted.currentTaskId(),
                TaskAction.APPROVE, "after timeout", key));
        assertThat(retried.nextTaskId()).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM approval_logs WHERE task_id=? AND action='APPROVE'",
                Integer.class, submitted.currentTaskId())).isEqualTo(1);
    }

    private void actAfterStart(long taskId, String keyPrefix, CountDownLatch start, CountDownLatch done,
                               AtomicInteger successes, AtomicReference<Throwable> failure) {
        try {
            start.await(5, TimeUnit.SECONDS);
            actions.act(3L, new ActOnTaskCommand(taskId, TaskAction.APPROVE, "race", keyPrefix + taskId));
            successes.incrementAndGet();
        } catch (Throwable ex) {
            failure.compareAndSet(null, ex);
        } finally {
            done.countDown();
        }
    }

    private SubmitApplicationResult submitDraft() {
        long applicationId = 8_000_000L + Instant.now().toEpochMilli() * 100 + SEQUENCE.incrementAndGet();
        jdbc.update("INSERT INTO applications (id, application_no, application_type, applicant_id, department_id, "
                        + "title, total_amount_minor, status) VALUES (?, ?, 'PROCUREMENT', 2, 1, '3C test', 1000, 'DRAFT')",
                applicationId, "3C-" + applicationId);
        jdbc.update("INSERT INTO procurement_details (application_id, reason, expected_date, budget_minor, "
                        + "single_source, single_source_reason) VALUES (?, 'test', '2027-01-01', 1000, FALSE, NULL)",
                applicationId);
        jdbc.update("INSERT INTO procurement_items (procurement_id, item_name, quantity, unit, unit_price_minor, "
                        + "line_total_minor, sequence_no) VALUES (?, 'one', 1, 'piece', 500, 500, 1), "
                        + "(?, 'two', 1, 'piece', 500, 500, 2)", applicationId, applicationId);
        long quote = Math.multiplyExact(applicationId, 10L);
        jdbc.update("INSERT INTO procurement_quotes (id, procurement_id, supplier_name, quote_total_minor, quoted_at, "
                        + "is_selected, selection_reason, purchase_url) "
                        + "VALUES (?, ?, 'one', 1000, '2026-12-01', TRUE, 'best', 'https://example.test/one'), "
                        + "(?, ?, 'two', 1100, '2026-12-01', FALSE, NULL, 'https://example.test/two')",
                quote, applicationId, quote + 1, applicationId);
        jdbc.update("UPDATE procurement_details SET chosen_quote_id=? WHERE application_id=?", quote, applicationId);
        bindQuoteScreenshots(applicationId, quote);
        return submission.submit(2L, new SubmitApplicationCommand(applicationId, 0, "submit-" + applicationId));
    }

    private void bindQuoteScreenshots(long applicationId, long firstQuoteId) {
        jdbc.update("INSERT INTO attachments (id, uploader_id, storage_key, original_name, mime_type, size_bytes, sha256) "
                        + "VALUES (?, 2, ?, 'quote-one.png', 'image/png', 128, REPEAT('1', 64)), "
                        + "(?, 2, ?, 'quote-two.png', 'image/png', 128, REPEAT('2', 64))",
                firstQuoteId, "3c/quote/" + firstQuoteId,
                firstQuoteId + 1, "3c/quote/" + (firstQuoteId + 1));
        jdbc.update("INSERT INTO attachment_binds (application_id, attachment_id, purpose, quote_id) "
                        + "VALUES (?, ?, 'QUOTE', ?), (?, ?, 'QUOTE', ?)",
                applicationId, firstQuoteId, firstQuoteId,
                applicationId, firstQuoteId + 1, firstQuoteId + 1);
    }

    private String status(String table, long id) {
        if (!table.equals("workflow_node_tasks") && !table.equals("workflow_instance_nodes")) {
            throw new IllegalArgumentException("unsupported table");
        }
        return jdbc.queryForObject("SELECT status FROM " + table + " WHERE id=?", String.class, id);
    }

    private WorkflowState state(long applicationId, long instanceId) {
        String application = jdbc.queryForObject("SELECT CONCAT(status, ':', row_version, ':', "
                + "COALESCE(DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s.%f'), 'NULL')) "
                + "FROM applications WHERE id=?", String.class, applicationId);
        String instance = jdbc.queryForObject("SELECT CONCAT(status, ':', row_version, ':', "
                + "COALESCE(current_node_id, 'NULL'), ':', "
                + "COALESCE(DATE_FORMAT(completed_at, '%Y-%m-%d %H:%i:%s.%f'), 'NULL')) "
                + "FROM workflow_instances WHERE id=?", String.class, instanceId);
        String nodes = jdbc.queryForObject("SELECT GROUP_CONCAT(CONCAT(id, ':', status, ':', "
                + "COALESCE(DATE_FORMAT(acted_at, '%Y-%m-%d %H:%i:%s.%f'), 'NULL')) "
                + "ORDER BY sequence_no SEPARATOR '|') FROM workflow_instance_nodes WHERE instance_id=?",
                String.class, instanceId);
        String tasks = jdbc.queryForObject("SELECT GROUP_CONCAT(CONCAT(t.id, ':', t.status, ':', "
                + "COALESCE(DATE_FORMAT(t.acted_at, '%Y-%m-%d %H:%i:%s.%f'), 'NULL')) "
                + "ORDER BY n.sequence_no, t.id SEPARATOR '|') FROM workflow_node_tasks t "
                + "JOIN workflow_instance_nodes n ON n.id=t.node_id WHERE n.instance_id=?",
                String.class, instanceId);
        int logs = jdbc.queryForObject("SELECT COUNT(*) FROM approval_logs WHERE application_id=?",
                Integer.class, applicationId);
        int idempotency = jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records r "
                + "WHERE r.operation='ACT_ON_TASK' AND r.resource_id IN (SELECT t.id FROM workflow_node_tasks t "
                + "JOIN workflow_instance_nodes n ON n.id=t.node_id WHERE n.instance_id=?)",
                Integer.class, instanceId);
        return new WorkflowState(application, instance, nodes, tasks, logs, idempotency);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }

    private record FailurePoint(String name, String target, boolean finalNode) { }
    private record WorkflowState(String application, String instance, String nodes, String tasks,
                                 int logs, int idempotency) { }
}
