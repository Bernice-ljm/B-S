package edu.zju.approval.workflow.runtime;

import edu.zju.approval.application.domain.ApplicationStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowInstanceTests {

    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 1, 1, 9, 0);

    @Test
    void applicationAndWorkflowStatusesRemainIndependent() {
        assertThat(ApplicationStatus.IN_APPROVAL.name()).isNotEqualTo(WorkflowInstanceStatus.PENDING.name());
    }

    @Test
    void sequentialApprovalActivatesOnlyTheNextNodeAndThenCompletes() {
        WorkflowInstance instance = instance(101L, 202L);
        assertThat(instance.nodes()).extracting(WorkflowNode::status)
                .containsExactly(WorkflowNodeStatus.PENDING, WorkflowNodeStatus.WAITING);

        instance.approveCurrent(101L, 999L, "ok", taskForNode(12L, 2L, 202L), CREATED.plusMinutes(1));
        assertThat(instance.nodes()).extracting(WorkflowNode::status)
                .containsExactly(WorkflowNodeStatus.APPROVED, WorkflowNodeStatus.PENDING);
        assertThat(instance.currentNodeId()).isEqualTo(2L);

        instance.approveCurrent(202L, 999L, "ok", null, CREATED.plusMinutes(2));
        assertThat(instance.status()).isEqualTo(WorkflowInstanceStatus.APPROVED);
        assertThat(instance.currentNodeId()).isNull();
        assertThat(instance.completedAt()).isEqualTo(CREATED.plusMinutes(2));
    }

    @Test
    void waitingAndCompletedNodesCannotBeHandled() {
        WorkflowInstance instance = instance(101L, 202L);
        assertThatThrownBy(() -> instance.nodes().get(1)
                .approve(202L, 999L, "early", CREATED.plusMinutes(1)))
                .isInstanceOf(InvalidWorkflowTransitionException.class);

        instance.approveCurrent(101L, 999L, "ok", taskForNode(12L, 2L, 202L), CREATED.plusMinutes(1));
        assertThatThrownBy(() -> instance.nodes().get(0)
                .approve(101L, 999L, "again", CREATED.plusMinutes(2)))
                .isInstanceOf(InvalidWorkflowTransitionException.class);
    }

    @Test
    void onlySnapshotAssigneeMayApproveAndApplicantCannotSelfApprove() {
        WorkflowInstance instance = instance(101L, 202L);
        assertThatThrownBy(() -> instance.approveCurrent(777L, 999L, "no", null, CREATED.plusMinutes(1)))
                .isInstanceOf(InvalidWorkflowTransitionException.class);
        assertThatThrownBy(() -> instance.approveCurrent(101L, 101L, "self", null, CREATED.plusMinutes(1)))
                .isInstanceOf(InvalidWorkflowTransitionException.class);
        assertThat(instance.nodes().get(0).task()).isPresent().get()
                .extracting(WorkflowTask::assigneeId).isEqualTo(101L);
    }

    @Test
    void rejectionAndWithdrawalCancelAllUnfinishedNodes() {
        WorkflowInstance rejected = instance(101L, 202L);
        rejected.rejectCurrent(101L, 999L, "reject", CREATED.plusMinutes(1));
        assertThat(rejected.status()).isEqualTo(WorkflowInstanceStatus.REJECTED);
        assertThat(rejected.currentNodeId()).isNull();
        assertThat(rejected.nodes()).extracting(WorkflowNode::status)
                .containsExactly(WorkflowNodeStatus.REJECTED, WorkflowNodeStatus.CANCELLED);

        WorkflowInstance withdrawn = instance(101L, 202L);
        withdrawn.withdraw(CREATED.plusMinutes(1));
        assertThat(withdrawn.status()).isEqualTo(WorkflowInstanceStatus.WITHDRAWN);
        assertThat(withdrawn.currentNodeId()).isNull();
        assertThat(withdrawn.nodes()).extracting(WorkflowNode::status)
                .containsExactly(WorkflowNodeStatus.CANCELLED, WorkflowNodeStatus.CANCELLED);
    }

    @Test
    void rejectsMultiplePendingNodesAndKeepsAssigneeSnapshot() {
        WorkflowTask firstTask = task(11L, 101L, WorkflowTaskStatus.PENDING, null);
        WorkflowTask secondTask = task(12L, 202L, WorkflowTaskStatus.PENDING, null);
        List<WorkflowNode> invalid = List.of(
                node(1L, 1, WorkflowNodeStatus.PENDING, firstTask, null),
                node(2L, 2, WorkflowNodeStatus.PENDING, secondTask, null));

        assertThatThrownBy(() -> new WorkflowInstance(1L, 50L, null, "PROCUREMENT_V1",
                WorkflowInstanceStatus.PENDING, 1L, 0, CREATED, CREATED, null, invalid))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most one pending");

        WorkflowInstance valid = instance(101L, 202L);
        long frozenAssignee = valid.nodes().get(0).task().orElseThrow().assigneeId();
        long laterPositionAssignment = 303L;
        assertThat(frozenAssignee).isEqualTo(101L).isNotEqualTo(laterPositionAssignment);
    }

    @Test
    void waitingNodeWithoutCreatedTaskCanBeCancelled() {
        WorkflowTask firstTask = task(11L, 101L, WorkflowTaskStatus.PENDING, null);
        WorkflowNode waitingWithoutTask = node(2L, 2, WorkflowNodeStatus.WAITING, null, null);
        WorkflowInstance instance = new WorkflowInstance(1L, 50L, null, "PROCUREMENT_V1",
                WorkflowInstanceStatus.PENDING, 1L, 0, CREATED, CREATED, null,
                List.of(node(1L, 1, WorkflowNodeStatus.PENDING, firstTask, null), waitingWithoutTask));

        instance.withdraw(CREATED.plusMinutes(1));

        assertThat(waitingWithoutTask.status()).isEqualTo(WorkflowNodeStatus.CANCELLED);
        assertThat(waitingWithoutTask.task()).isEmpty();
    }

    @Test
    void rejectsNodeTaskStateMismatchAndTerminalInstancesWithUnfinishedNodes() {
        WorkflowTask pendingTask = task(11L, 101L, WorkflowTaskStatus.PENDING, null);
        assertThatThrownBy(() -> node(1L, 1, WorkflowNodeStatus.APPROVED, pendingTask, CREATED))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("states must agree");

        WorkflowNode waiting = node(2L, 2, WorkflowNodeStatus.WAITING, null, null);
        assertThatThrownBy(() -> new WorkflowInstance(1L, 50L, null, "PROCUREMENT_V1",
                WorkflowInstanceStatus.APPROVED, null, 0, CREATED, CREATED, CREATED, List.of(waiting)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unfinished node");
    }

    @Test
    void activationAtomicallyAddsTheNewTaskAndRejectsWrongOrDuplicateTasks() {
        WorkflowNode waiting = node(2L, 2, WorkflowNodeStatus.WAITING, null, null);
        WorkflowTask wrongNode = taskForNode(12L, 3L, 202L);
        assertThatThrownBy(() -> waiting.activate(wrongNode))
                .isInstanceOf(InvalidWorkflowTransitionException.class);
        assertThat(waiting.status()).isEqualTo(WorkflowNodeStatus.WAITING);
        assertThat(waiting.tasks()).isEmpty();

        WorkflowTask task = taskForNode(12L, 2L, 202L);
        waiting.activate(task);
        assertThat(waiting.status()).isEqualTo(WorkflowNodeStatus.PENDING);
        assertThat(waiting.tasks()).containsExactly(task);
        assertThatThrownBy(() -> waiting.activate(taskForNode(13L, 2L, 202L)))
                .isInstanceOf(InvalidWorkflowTransitionException.class);
        assertThat(waiting.tasks()).containsExactly(task);
    }

    @Test
    void immutableApprovalLogUsesApplicationStatusAndResolvesInstanceThroughNode() {
        WorkflowNode node = instance(101L, 202L).nodes().get(0);
        ApprovalLog log = new ApprovalLog(1L, 50L, 1L, 11L, 90L, 101L,
                ApprovalAction.SUBMIT, null, null, null, ApplicationStatus.IN_APPROVAL,
                "request-1", CREATED);
        assertThat(log.resultStatus()).isEqualTo(ApplicationStatus.IN_APPROVAL);
        assertThat(log.workflowInstanceId(node)).isEqualTo(1L);
    }

    @Test
    void allNodeWaitsForEveryApprovalBeforeAdvancing() {
        WorkflowInstance instance = multiTaskInstance(ApprovalMode.ALL);

        instance.approveCurrent(101L, 999L, "first", null, CREATED.plusMinutes(1));
        assertThat(instance.status()).isEqualTo(WorkflowInstanceStatus.PENDING);
        assertThat(instance.currentNodeId()).isEqualTo(1L);
        assertThat(instance.nodes().getFirst().status()).isEqualTo(WorkflowNodeStatus.PENDING);

        instance.approveCurrent(102L, 999L, "second", null, CREATED.plusMinutes(2));
        assertThat(instance.status()).isEqualTo(WorkflowInstanceStatus.APPROVED);
        assertThat(instance.nodes().getFirst().status()).isEqualTo(WorkflowNodeStatus.APPROVED);
    }

    @Test
    void anyOneNodeWaitsAfterPartialRejectionAndRejectsOnlyWhenExhausted() {
        WorkflowInstance instance = multiTaskInstance(ApprovalMode.ANY_ONE);

        instance.rejectCurrent(101L, 999L, "first no", CREATED.plusMinutes(1));
        assertThat(instance.status()).isEqualTo(WorkflowInstanceStatus.PENDING);
        assertThat(instance.currentNodeId()).isEqualTo(1L);

        instance.rejectCurrent(102L, 999L, "second no", CREATED.plusMinutes(2));
        assertThat(instance.status()).isEqualTo(WorkflowInstanceStatus.REJECTED);
        assertThat(instance.currentNodeId()).isNull();
    }

    @Test
    void anyOneApprovalCancelsRemainingPendingTasks() {
        WorkflowInstance instance = multiTaskInstance(ApprovalMode.ANY_ONE);

        instance.approveCurrent(101L, 999L, "yes", null, CREATED.plusMinutes(1));

        assertThat(instance.status()).isEqualTo(WorkflowInstanceStatus.APPROVED);
        assertThat(instance.nodes().getFirst().tasks()).extracting(WorkflowTask::status)
                .containsExactly(WorkflowTaskStatus.APPROVED, WorkflowTaskStatus.CANCELLED);
    }

    @Test
    void transferChangesOnlyCurrentAssignmentAndTransferMetadata() {
        WorkflowTask task = new WorkflowTask(11L, 1L, 91L, 101L, 101L,
                WorkflowTaskStatus.PENDING, null, null, null, CREATED, CREATED);

        task.transferTo(202L, CREATED.plusMinutes(1));

        assertThat(task.assigneeSnapshotId()).isEqualTo(91L);
        assertThat(task.initialAssigneeId()).isEqualTo(101L);
        assertThat(task.createdAt()).isEqualTo(CREATED);
        assertThat(task.assigneeId()).isEqualTo(202L);
        assertThat(task.transferredFromId()).isEqualTo(101L);
        assertThat(task.updatedAt()).isEqualTo(CREATED.plusMinutes(1));
    }

    private WorkflowInstance instance(long firstAssignee, long secondAssignee) {
        WorkflowTask firstTask = task(11L, firstAssignee, WorkflowTaskStatus.PENDING, null);
        return new WorkflowInstance(1L, 50L, null, "PROCUREMENT_V1",
                WorkflowInstanceStatus.PENDING, 1L, 0, CREATED, CREATED, null,
                List.of(
                        node(1L, 1, WorkflowNodeStatus.PENDING, firstTask, null),
                        node(2L, 2, WorkflowNodeStatus.WAITING, null, null)));
    }

    private WorkflowInstance multiTaskInstance(ApprovalMode mode) {
        var tasks = List.of(
                task(11L, 101L, WorkflowTaskStatus.PENDING, null),
                task(12L, 102L, WorkflowTaskStatus.PENDING, null));
        var node = new WorkflowNode(1L, 1L, 1, "Multi", mode, true,
                "{}", WorkflowNodeStatus.PENDING, tasks, null, CREATED);
        return new WorkflowInstance(1L, 50L, null, "PROCUREMENT_V1",
                WorkflowInstanceStatus.PENDING, 1L, 0, CREATED, CREATED, null, List.of(node));
    }

    private WorkflowNode node(Long id, int sequence, WorkflowNodeStatus status,
                              WorkflowTask task, LocalDateTime actedAt) {
        return new WorkflowNode(id, 1L, sequence, "Node " + sequence, "{\"duty\":\"FINANCE\"}",
                status, task, actedAt, CREATED);
    }

    private WorkflowTask task(Long id, long assignee, WorkflowTaskStatus status, LocalDateTime actedAt) {
        return new WorkflowTask(id, id - 10L, assignee, status, null, actedAt, CREATED);
    }

    private WorkflowTask taskForNode(Long id, Long nodeId, long assignee) {
        return new WorkflowTask(id, nodeId, id + 100, assignee, assignee,
                WorkflowTaskStatus.PENDING, null, null, null, CREATED, CREATED);
    }
}
