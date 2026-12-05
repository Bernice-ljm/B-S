package edu.zju.approval.workflow.write;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.LocalDateTime;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.workflow.approver.ApproverResolutionResult;
import edu.zju.approval.workflow.definition.DefaultFixedWorkflowRegistry;
import edu.zju.approval.workflow.runtime.WorkflowInstanceStatus;
import edu.zju.approval.workflow.runtime.WorkflowNodeStatus;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;

@SpringBootTest
@TestPropertySource(properties = "spring.autoconfigure.exclude=")
@EnabledIfEnvironmentVariable(named = "STAGE2A_TEST_DB_URL", matches = ".+")
class WorkflowWriteMapperIntegrationTests {
    @Autowired private WorkflowWriteMapper mapper;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 2, 1, 10, 0);
    private static final AtomicLong APPLICATION_IDS = new AtomicLong(Instant.now().toEpochMilli() * 100);

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("STAGE2A_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> required("STAGE2A_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("STAGE2A_TEST_DB_PASSWORD"));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("app.persistence.enabled", () -> true);
        registry.add("mybatis.mapper-locations", () -> "classpath*:mapper/*/*.xml");
    }

    @Test void locksAndUpdatesRowsInTheSpecifiedOrder() {
        long app = nextApplicationId();
        fixture(app);
        assertThat(mapper.lockApplication(app)).isPresent();
        var instance = mapper.lockWorkflowInstanceByApplicationId(app).orElseThrow();
        assertThat(mapper.lockNodesByInstanceId(instance.id())).extracting(LockedWorkflowNode::sequenceNo)
                .containsExactly(1, 2);
        assertThat(mapper.lockAssigneeSnapshotsByNodeId(app + 20))
                .extracting(LockedWorkflowAssigneeSnapshot::assigneeSequenceNo).containsExactly(1, 2);
        assertThat(mapper.lockTasksByNodeId(app + 20)).extracting(LockedWorkflowTask::id)
                .containsExactly(app + 40, app + 41);
        assertThat(mapper.updateTaskStatus(app + 40, app + 20, 3L,
                edu.zju.approval.workflow.runtime.WorkflowTaskStatus.PENDING,
                edu.zju.approval.workflow.runtime.WorkflowTaskStatus.APPROVED, "ok", NOW)).isEqualTo(1);
        assertThat(mapper.updateTaskStatus(app + 40, app + 20, 3L,
                edu.zju.approval.workflow.runtime.WorkflowTaskStatus.PENDING,
                edu.zju.approval.workflow.runtime.WorkflowTaskStatus.APPROVED, "again", NOW)).isZero();
    }

    @Test void createsAndReadsCompleteDefinitionRuleAndAssigneeSnapshots() {
        long app = nextApplicationId();
        jdbc().update("INSERT INTO applications (id, application_no, application_type, applicant_id, department_id, title, status) VALUES (?, ?, 'PROCUREMENT', 2, 1, 'snapshot', 'DRAFT')",
                app, "SNAPSHOT-" + app);
        var codec = new WorkflowSnapshotCodec(new ObjectMapper().findAndRegisterModules());
        var definition = new DefaultFixedWorkflowRegistry().currentFor(ApplicationType.PROCUREMENT);
        var frozen = codec.freezeDefinition(definition, Instant.parse("2026-12-04T08:30:15.123Z"));
        var instance = CreateWorkflowInstanceCommand.ready(app, null,
                DefaultFixedWorkflowRegistry.PROCUREMENT_V1, frozen, WorkflowInstanceStatus.PENDING, codec);
        assertThat(mapper.insertWorkflowInstance(instance)).isEqualTo(1);
        assertThat(instance.getId()).isPositive();

        var frozenRule = codec.freezeRule(frozen, definition.nodes().getFirst(), true);
        var node = CreateWorkflowNodeCommand.ready(instance.getId(), frozenRule,
                WorkflowNodeStatus.WAITING, codec);
        assertThat(mapper.insertWorkflowNode(node)).isEqualTo(1);
        assertThat(node.getId()).isPositive();
        var assignee = new CreateAssigneeSnapshotCommand(node.getId(),
                new ApproverResolutionResult.ResolvedApprover(3,
                        ApproverResolutionResult.SourceType.DIRECT_USER, null, 1));
        assertThat(mapper.insertAssigneeSnapshot(assignee)).isEqualTo(1);
        assertThat(assignee.getId()).isPositive();

        var lockedInstance = mapper.lockWorkflowInstanceByApplicationId(app).orElseThrow();
        assertThat(lockedInstance.definitionSnapshotState()).isEqualTo(SnapshotPersistenceState.READY);
        assertThat(codec.readDefinition(lockedInstance.definitionSnapshot())).isNotNull();
        assertThat(lockedInstance.definitionSnapshotHash()).isEqualTo(codec.definitionHash(frozen));
        var lockedNode = mapper.lockNodesByInstanceId(instance.getId()).getFirst();
        assertThat(lockedNode.ruleSnapshotState()).isEqualTo(SnapshotPersistenceState.READY);
        assertThat(codec.readRule(lockedNode.ruleSnapshot())).isNotNull();
        assertThat(lockedNode.nodeDefinitionHash()).isEqualTo(frozenRule.nodeDefinitionHash());
        assertThat(mapper.lockAssigneeSnapshotsByNodeId(node.getId())).singleElement()
                .extracting(LockedWorkflowAssigneeSnapshot::assigneeId).isEqualTo(3L);
    }

    @Test void duplicateIdempotencyKeyClaimsTheSameRecordAndDifferentKeysRemainIndependent() {
        long app = nextApplicationId();
        fixture(app);
        String firstKey = "same-key-" + app;
        String secondKey = "other-key-" + app;
        var first = new CreateIdempotencyRecordCommand(2L, "APPROVE_TASK", firstKey, app, 0, hash());
        var duplicate = new CreateIdempotencyRecordCommand(2L, "APPROVE_TASK", firstKey, app, 0, hash());
        assertThat(mapper.insertIdempotencyRecord(first)).isEqualTo(1);
        assertThat(mapper.insertIdempotencyRecord(duplicate)).isEqualTo(1);
        assertThat(duplicate.getId()).isEqualTo(first.getId());
        assertThat(mapper.lockIdempotencyRecord(2L, "APPROVE_TASK", firstKey)).get()
                .extracting(LockedIdempotencyRecord::id).isEqualTo(first.getId());
        assertThat(mapper.insertIdempotencyRecord(new CreateIdempotencyRecordCommand(
                2L, "APPROVE_TASK", secondKey, app, 0, hash()))).isEqualTo(1);
        assertThat(mapper.lockIdempotencyRecord(2L, "APPROVE_TASK", secondKey)).isPresent();
    }

    @Test void secondConnectionBlocksOnAnExplicitApplicationLock() throws Exception {
        long app = nextApplicationId();
        fixture(app);
        String url = required("STAGE2A_TEST_DB_URL");
        var acquired = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var blocked = new CountDownLatch(1);
        Thread holder = Thread.ofVirtual().start(() -> lockApplication(url, app, acquired, release));
        assertThat(acquired.await(5, TimeUnit.SECONDS)).isTrue();
        Thread waiter = Thread.ofVirtual().start(() -> {
            try (Connection connection = DriverManager.getConnection(url, required("STAGE2A_TEST_DB_USERNAME"), required("STAGE2A_TEST_DB_PASSWORD"))) {
                connection.setAutoCommit(false);
                try (Statement statement = connection.createStatement()) {
                    statement.execute("SELECT id FROM applications WHERE id = " + app + " FOR UPDATE");
                    blocked.countDown();
                }
                connection.rollback();
            } catch (Exception exception) { throw new RuntimeException(exception); }
        });
        Thread.sleep(250);
        assertThat(blocked.getCount()).isEqualTo(1);
        release.countDown();
        holder.join(5000); waiter.join(5000);
        assertThat(blocked.await(1, TimeUnit.SECONDS)).isTrue();
    }

    @Test void databaseRejectsDuplicateSnapshotWrongSnapshotIdentityAndInvalidInitialAssignment() {
        long app = nextApplicationId();
        fixture(app);

        assertThatThrownBy(() -> mapper.insertTask(new CreateWorkflowTaskCommand(app + 20, app + 30, 3L)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> mapper.insertTask(new CreateWorkflowTaskCommand(app + 21, app + 30, 3L)))
                .isInstanceOf(DataIntegrityViolationException.class);

        jdbc().update("INSERT INTO workflow_node_assignees (id, node_id, assignee_id, assignee_sequence_no, resolution_type) VALUES (?, ?, 3, 1, 'DIRECT_USER')",
                app + 32, app + 21);
        var invalidInitialAssignment = new CreateWorkflowTaskCommand(app + 21, app + 32, 4L);
        assertThatThrownBy(() -> mapper.insertTask(invalidInitialAssignment))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("fk_task_snapshot_identity");
    }

    @Test void concurrentConditionalUpdatesOfTheSameTaskSerializeAndOnlyOneWins() throws Exception {
        long app = nextApplicationId();
        fixture(app);
        String url = required("STAGE2A_TEST_DB_URL");
        var acquired = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var completed = new CountDownLatch(1);
        var affectedRows = new AtomicInteger(-1);
        var failure = new AtomicReference<Throwable>();

        Thread holder = Thread.ofVirtual().start(() -> lockRow(url,
                "SELECT id FROM workflow_node_tasks WHERE id = " + (app + 40) + " FOR UPDATE",
                acquired, release, failure));
        assertThat(acquired.await(5, TimeUnit.SECONDS)).isTrue();
        Thread waiter = Thread.ofVirtual().start(() -> {
            try (Connection connection = connection(url); Statement statement = connection.createStatement()) {
                connection.setAutoCommit(false);
                affectedRows.set(statement.executeUpdate("UPDATE workflow_node_tasks SET status = 'APPROVED', "
                        + "acted_at = CURRENT_TIMESTAMP(3) WHERE id = " + (app + 40) + " AND status = 'PENDING'"));
                connection.commit();
            } catch (Throwable exception) {
                failure.compareAndSet(null, exception);
            } finally {
                completed.countDown();
            }
        });
        Thread.sleep(250);
        assertThat(completed.getCount()).isEqualTo(1);
        release.countDown();
        holder.join(5000);
        waiter.join(5000);
        assertThat(failure.get()).isNull();
        assertThat(completed.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(affectedRows.get()).isEqualTo(1);
        assertThat(mapper.updateTaskStatus(app + 40, app + 20, 3L,
                edu.zju.approval.workflow.runtime.WorkflowTaskStatus.PENDING,
                edu.zju.approval.workflow.runtime.WorkflowTaskStatus.REJECTED, "late", NOW)).isZero();
    }

    @Test void concurrentActivationCannotCreateTwoTasksForOneSnapshotSlot() throws Exception {
        long app = nextApplicationId();
        fixture(app);
        long snapshot = app + 32;
        jdbc().update("INSERT INTO workflow_node_assignees (id, node_id, assignee_id, assignee_sequence_no, resolution_type) VALUES (?, ?, 3, 1, 'DIRECT_USER')",
                snapshot, app + 21);
        assertConcurrentUniqueInsert(
                "INSERT INTO workflow_node_tasks (node_id, assignee_snapshot_id, initial_assignee_id, assignee_id, status) "
                        + "VALUES (" + (app + 21) + ", " + snapshot + ", 3, 3, 'PENDING')");
    }

    @Test void concurrentSameIdempotencyKeyAllowsExactlyOneInsert() throws Exception {
        long app = nextApplicationId();
        fixture(app);
        String key = "race-" + app;
        assertConcurrentUniqueInsert("INSERT INTO idempotency_records "
                + "(actor_id, operation, idempotency_key, resource_id, request_hash, status) VALUES "
                + "(2, 'APPROVE_TASK', '" + key + "', " + app + ", '" + hash() + "', 'PROCESSING')");
    }

    private static void lockApplication(String url, long app, CountDownLatch acquired, CountDownLatch release) {
        try (Connection connection = DriverManager.getConnection(url, required("STAGE2A_TEST_DB_USERNAME"), required("STAGE2A_TEST_DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute("SELECT id FROM applications WHERE id = " + app + " FOR UPDATE");
                acquired.countDown(); release.await(5, TimeUnit.SECONDS); connection.rollback();
            }
        } catch (Exception exception) { throw new RuntimeException(exception); }
    }

    private static void lockRow(String url, String sql, CountDownLatch acquired,
                                CountDownLatch release, AtomicReference<Throwable> failure) {
        try (Connection connection = connection(url); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute(sql);
            acquired.countDown();
            release.await(5, TimeUnit.SECONDS);
            connection.rollback();
        } catch (Throwable exception) {
            failure.compareAndSet(null, exception);
            acquired.countDown();
        }
    }

    private static void assertConcurrentUniqueInsert(String sql) throws Exception {
        String url = required("STAGE2A_TEST_DB_URL");
        var firstInserted = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        var secondCompleted = new CountDownLatch(1);
        var duplicateRejected = new AtomicInteger();
        var failure = new AtomicReference<Throwable>();
        Thread first = Thread.ofVirtual().start(() -> {
            try (Connection connection = connection(url); Statement statement = connection.createStatement()) {
                connection.setAutoCommit(false);
                statement.executeUpdate(sql);
                firstInserted.countDown();
                releaseFirst.await(5, TimeUnit.SECONDS);
                connection.commit();
            } catch (Throwable exception) {
                failure.compareAndSet(null, exception);
                firstInserted.countDown();
            }
        });
        assertThat(firstInserted.await(5, TimeUnit.SECONDS)).isTrue();
        Thread second = Thread.ofVirtual().start(() -> {
            try (Connection connection = connection(url); Statement statement = connection.createStatement()) {
                statement.executeUpdate(sql);
                failure.compareAndSet(null, new AssertionError("Second unique insert unexpectedly succeeded"));
            } catch (SQLIntegrityConstraintViolationException expected) {
                duplicateRejected.incrementAndGet();
            } catch (Throwable exception) {
                failure.compareAndSet(null, exception);
            } finally {
                secondCompleted.countDown();
            }
        });
        Thread.sleep(250);
        assertThat(secondCompleted.getCount()).isEqualTo(1);
        releaseFirst.countDown();
        first.join(5000);
        second.join(5000);
        assertThat(failure.get()).isNull();
        assertThat(secondCompleted.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(duplicateRejected.get()).isEqualTo(1);
    }

    private static Connection connection(String url) throws java.sql.SQLException {
        return DriverManager.getConnection(url, required("STAGE2A_TEST_DB_USERNAME"),
                required("STAGE2A_TEST_DB_PASSWORD"));
    }

    private void fixture(long app) {
        var jdbc = jdbc();
        jdbc.update("INSERT INTO applications (id, application_no, application_type, applicant_id, department_id, title, status, submitted_at) VALUES (?, ?, 'PROCUREMENT', 2, 1, 'write', 'IN_APPROVAL', CURRENT_TIMESTAMP(3))", app, "WRITE-" + app);
        long instance = app + 10;
        jdbc.update("INSERT INTO workflow_instances (id, application_id, fixed_workflow_version_key, definition_snapshot, definition_snapshot_hash, definition_snapshot_state, status) VALUES (?, ?, 'WRITE_TEST_V1', JSON_OBJECT('schemaVersion', 1), CONCAT('sha256:', REPEAT('a', 64)), 'READY', 'PENDING')", instance, app);
        jdbc.update("INSERT INTO workflow_instance_nodes (id, instance_id, sequence_no, node_name, approval_mode, condition_result_snapshot, rule_snapshot, node_definition_hash, rule_snapshot_state, status) VALUES (?, ?, 1, 'one', 'ALL', TRUE, JSON_OBJECT('schemaVersion', 1, 'nodeDefinitionHash', CONCAT('sha256:', REPEAT('b', 64))), CONCAT('sha256:', REPEAT('b', 64)), 'READY', 'PENDING'), (?, ?, 2, 'two', 'SINGLE', TRUE, JSON_OBJECT('schemaVersion', 1, 'nodeDefinitionHash', CONCAT('sha256:', REPEAT('c', 64))), CONCAT('sha256:', REPEAT('c', 64)), 'READY', 'WAITING')", app + 20, instance, app + 21, instance);
        jdbc.update("UPDATE workflow_instances SET current_node_id = ? WHERE id = ?", app + 20, instance);
        jdbc.update("INSERT INTO workflow_node_assignees (id, node_id, assignee_id, assignee_sequence_no, resolution_type) VALUES (?, ?, 3, 1, 'DIRECT_USER'), (?, ?, 4, 2, 'DIRECT_USER')", app + 30, app + 20, app + 31, app + 20);
        jdbc.update("INSERT INTO workflow_node_tasks (id, node_id, assignee_snapshot_id, initial_assignee_id, assignee_id, status) VALUES (?, ?, ?, 3, 3, 'PENDING'), (?, ?, ?, 4, 4, 'PENDING')", app + 40, app + 20, app + 30, app + 41, app + 20, app + 31);
    }
    private static org.springframework.jdbc.core.JdbcTemplate jdbc() {
        return new org.springframework.jdbc.core.JdbcTemplate(
                new org.springframework.jdbc.datasource.DriverManagerDataSource(required("STAGE2A_TEST_DB_URL"),
                        required("STAGE2A_TEST_DB_USERNAME"), required("STAGE2A_TEST_DB_PASSWORD")));
    }
    private static long nextApplicationId() { return APPLICATION_IDS.addAndGet(100); }
    private static String hash() { return "a".repeat(64); }
    private static String required(String name) { var value = System.getenv(name); if (value == null || value.isBlank()) throw new IllegalStateException(name); return value; }
}
