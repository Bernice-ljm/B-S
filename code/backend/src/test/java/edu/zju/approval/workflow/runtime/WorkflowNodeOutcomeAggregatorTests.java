package edu.zju.approval.workflow.runtime;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowNodeOutcomeAggregatorTests {
    private final WorkflowNodeOutcomeAggregator aggregator = new WorkflowNodeOutcomeAggregator();
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 1, 1, 0, 0);

    @Test void singleApprovesAndRejects() {
        assertThat(decide(ApprovalMode.SINGLE, List.of(task(1, WorkflowTaskStatus.PENDING)), 1, WorkflowTaskStatus.APPROVED).targetStatus()).isEqualTo(WorkflowNodeStatus.APPROVED);
        assertThat(decide(ApprovalMode.SINGLE, List.of(task(1, WorkflowTaskStatus.PENDING)), 1, WorkflowTaskStatus.REJECTED).targetStatus()).isEqualTo(WorkflowNodeStatus.REJECTED);
    }
    @Test void allWaitsUntilEveryoneApprovesAndCancelsAfterRejection() {
        assertThat(decide(ApprovalMode.ALL,
                List.of(task(1, WorkflowTaskStatus.PENDING), task(2, WorkflowTaskStatus.PENDING)),
                1, WorkflowTaskStatus.APPROVED).targetStatus()).isEqualTo(WorkflowNodeStatus.PENDING);
        assertThat(decide(ApprovalMode.ALL, List.of(task(1, WorkflowTaskStatus.APPROVED), task(2, WorkflowTaskStatus.PENDING)), 2, WorkflowTaskStatus.APPROVED).targetStatus()).isEqualTo(WorkflowNodeStatus.APPROVED);
        var decision = decide(ApprovalMode.ALL, List.of(task(1, WorkflowTaskStatus.PENDING), task(2, WorkflowTaskStatus.PENDING)), 1, WorkflowTaskStatus.REJECTED);
        assertThat(decision.targetStatus()).isEqualTo(WorkflowNodeStatus.REJECTED);
        assertThat(decision.pendingTaskIdsToCancel()).containsExactly(2L);
    }
    @Test void anyOneWaitsAfterPartialRejectionApprovesOnceAndRejectsWhenExhausted() {
        assertThat(decide(ApprovalMode.ANY_ONE, List.of(task(1, WorkflowTaskStatus.PENDING), task(2, WorkflowTaskStatus.PENDING)), 1, WorkflowTaskStatus.REJECTED).targetStatus()).isEqualTo(WorkflowNodeStatus.PENDING);
        var approved = decide(ApprovalMode.ANY_ONE, List.of(task(1, WorkflowTaskStatus.PENDING), task(2, WorkflowTaskStatus.PENDING)), 1, WorkflowTaskStatus.APPROVED);
        assertThat(approved.targetStatus()).isEqualTo(WorkflowNodeStatus.APPROVED);
        assertThat(approved.pendingTaskIdsToCancel()).containsExactly(2L);
        assertThat(decide(ApprovalMode.ANY_ONE, List.of(task(1, WorkflowTaskStatus.REJECTED), task(2, WorkflowTaskStatus.PENDING)), 2, WorkflowTaskStatus.REJECTED).targetStatus()).isEqualTo(WorkflowNodeStatus.REJECTED);
    }
    @Test void rejectsInvalidInputWithoutMutatingTasks() {
        var pending = task(1, WorkflowTaskStatus.PENDING);
        assertThatThrownBy(() -> decide(ApprovalMode.SINGLE, List.of(pending, task(2, WorkflowTaskStatus.PENDING)), 1, WorkflowTaskStatus.APPROVED)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> aggregator.decide(ApprovalMode.ALL, WorkflowNodeStatus.APPROVED, List.of(pending), 1, WorkflowTaskStatus.APPROVED)).isInstanceOf(InvalidWorkflowTransitionException.class);
        assertThatThrownBy(() -> decide(ApprovalMode.ALL,
                List.of(pending, task(2, WorkflowTaskStatus.CANCELLED)), 1, WorkflowTaskStatus.APPROVED))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> decide(ApprovalMode.ALL, List.of(pending, pending), 1,
                WorkflowTaskStatus.APPROVED)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> decide(ApprovalMode.ALL, List.of(pending), 99,
                WorkflowTaskStatus.APPROVED)).isInstanceOf(InvalidWorkflowTransitionException.class);
        assertThat(pending.status()).isEqualTo(WorkflowTaskStatus.PENDING);
    }
    private WorkflowNodeDecision decide(ApprovalMode mode, List<WorkflowTask> tasks, long id, WorkflowTaskStatus outcome) {
        return aggregator.decide(mode, WorkflowNodeStatus.PENDING, tasks, id, outcome);
    }
    private WorkflowTask task(long id, WorkflowTaskStatus status) {
        return new WorkflowTask(id, 10L, id + 100, id + 1, id + 1, status, null,
                status == WorkflowTaskStatus.PENDING ? null : TIME, null, TIME, TIME);
    }
}
