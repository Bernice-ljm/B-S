package edu.zju.approval.workflow.runtime;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Pure aggregation rule; persistence and task mutation remain outside this type. */
public final class WorkflowNodeOutcomeAggregator {

    public WorkflowNodeDecision decide(ApprovalMode mode, WorkflowNodeStatus nodeStatus,
                                        List<WorkflowTask> tasks, long handledTaskId,
                                        WorkflowTaskStatus handledResult) {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(nodeStatus, "nodeStatus");
        Objects.requireNonNull(tasks, "tasks");
        Objects.requireNonNull(handledResult, "handledResult");
        if (nodeStatus != WorkflowNodeStatus.PENDING) {
            throw new InvalidWorkflowTransitionException("Only a pending node can aggregate a task result");
        }
        if (handledResult != WorkflowTaskStatus.APPROVED && handledResult != WorkflowTaskStatus.REJECTED) {
            throw new IllegalArgumentException("Handled result must be APPROVED or REJECTED");
        }
        if (tasks.isEmpty() || (mode == ApprovalMode.SINGLE && tasks.size() != 1)) {
            throw new IllegalArgumentException("Task count is invalid for approval mode " + mode);
        }
        var identifiers = new HashSet<Long>();
        WorkflowTask handled = null;
        for (var task : tasks) {
            if (task == null || task.id() == null || !identifiers.add(task.id())) {
                throw new IllegalArgumentException("Tasks must be non-null and have unique ids");
            }
            if (task.status() != WorkflowTaskStatus.PENDING
                    && task.status() != WorkflowTaskStatus.APPROVED
                    && task.status() != WorkflowTaskStatus.REJECTED) {
                throw new IllegalArgumentException("A pending node cannot aggregate cancelled tasks");
            }
            if (task.id() == handledTaskId) handled = task;
        }
        if (handled == null || handled.status() != WorkflowTaskStatus.PENDING) {
            throw new InvalidWorkflowTransitionException("Handled task must be a member pending task");
        }

        boolean anyApproved = handledResult == WorkflowTaskStatus.APPROVED
                || tasks.stream().anyMatch(task -> task.id() != handledTaskId
                && task.status() == WorkflowTaskStatus.APPROVED);
        boolean anyRejected = handledResult == WorkflowTaskStatus.REJECTED
                || tasks.stream().anyMatch(task -> task.id() != handledTaskId
                && task.status() == WorkflowTaskStatus.REJECTED);
        boolean allApproved = tasks.stream().allMatch(task -> task.id() == handledTaskId
                ? handledResult == WorkflowTaskStatus.APPROVED
                : task.status() == WorkflowTaskStatus.APPROVED);
        boolean allRejected = tasks.stream().allMatch(task -> task.id() == handledTaskId
                ? handledResult == WorkflowTaskStatus.REJECTED
                : task.status() == WorkflowTaskStatus.REJECTED);

        WorkflowNodeStatus target = switch (mode) {
            case SINGLE -> handledResult == WorkflowTaskStatus.APPROVED
                    ? WorkflowNodeStatus.APPROVED : WorkflowNodeStatus.REJECTED;
            case ALL -> anyRejected ? WorkflowNodeStatus.REJECTED
                    : allApproved ? WorkflowNodeStatus.APPROVED : WorkflowNodeStatus.PENDING;
            case ANY_ONE -> anyApproved ? WorkflowNodeStatus.APPROVED
                    : allRejected ? WorkflowNodeStatus.REJECTED : WorkflowNodeStatus.PENDING;
        };
        var cancelled = target == WorkflowNodeStatus.PENDING ? List.<Long>of() : tasks.stream()
                .filter(task -> task.id() != handledTaskId && task.status() == WorkflowTaskStatus.PENDING)
                .map(WorkflowTask::id).toList();
        return new WorkflowNodeDecision(target, cancelled);
    }
}
