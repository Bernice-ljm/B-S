package edu.zju.approval.workflow.runtime;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.List;
import java.util.ArrayList;

public final class WorkflowNode {

    private final Long id;
    private final Long instanceId;
    private final int sequenceNo;
    private final String nodeName;
    private final ApprovalMode approvalMode;
    private final boolean conditionResultSnapshot;
    private final String ruleSnapshot;
    private final List<WorkflowTask> tasks;
    private final LocalDateTime createdAt;
    private WorkflowNodeStatus status;
    private LocalDateTime actedAt;

    public WorkflowNode(Long id, Long instanceId, int sequenceNo, String nodeName,
                        String ruleSnapshot, WorkflowNodeStatus status, WorkflowTask task,
                        LocalDateTime actedAt, LocalDateTime createdAt) {
        this(id, instanceId, sequenceNo, nodeName, ApprovalMode.SINGLE, true, ruleSnapshot,
                status, task == null ? List.of() : List.of(task), actedAt, createdAt);
    }

    public WorkflowNode(Long id, Long instanceId, int sequenceNo, String nodeName,
                        ApprovalMode approvalMode, boolean conditionResultSnapshot,
                        String ruleSnapshot, WorkflowNodeStatus status, List<WorkflowTask> tasks,
                        LocalDateTime actedAt, LocalDateTime createdAt) {
        if (sequenceNo <= 0) {
            throw new IllegalArgumentException("sequenceNo must be positive");
        }
        this.id = id;
        this.instanceId = instanceId;
        this.sequenceNo = sequenceNo;
        this.nodeName = Objects.requireNonNull(nodeName, "nodeName");
        this.approvalMode = Objects.requireNonNull(approvalMode, "approvalMode");
        this.conditionResultSnapshot = conditionResultSnapshot;
        this.ruleSnapshot = Objects.requireNonNull(ruleSnapshot, "ruleSnapshot");
        this.status = Objects.requireNonNull(status, "status");
        this.tasks = new ArrayList<>(Objects.requireNonNull(tasks, "tasks"));
        this.actedAt = actedAt;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        validateTaskState();
    }

    public void activate(WorkflowTask newTask) {
        if (status != WorkflowNodeStatus.WAITING) {
            throw new InvalidWorkflowTransitionException("Only a waiting node can be activated");
        }
        if (!conditionResultSnapshot || !tasks.isEmpty()) {
            throw new InvalidWorkflowTransitionException("A waiting applicable node without a task is required");
        }
        if (newTask == null || newTask.status() != WorkflowTaskStatus.PENDING
                || newTask.actedAt() != null || !Objects.equals(id, newTask.nodeId())) {
            throw new InvalidWorkflowTransitionException("The new pending task must belong to this node");
        }
        tasks.add(newTask);
        status = WorkflowNodeStatus.PENDING;
    }

    void approve(long actorId, long applicantId, String opinion, LocalDateTime occurredAt) {
        requirePending();
        var task = requireActionableTask(actorId);
        var decision = new WorkflowNodeOutcomeAggregator().decide(
                approvalMode, status, tasks, task.id(), WorkflowTaskStatus.APPROVED);
        task.approve(actorId, applicantId, opinion, occurredAt);
        applyDecision(decision, occurredAt);
    }

    void reject(long actorId, long applicantId, String opinion, LocalDateTime occurredAt) {
        requirePending();
        var task = requireActionableTask(actorId);
        var decision = new WorkflowNodeOutcomeAggregator().decide(
                approvalMode, status, tasks, task.id(), WorkflowTaskStatus.REJECTED);
        task.reject(actorId, applicantId, opinion, occurredAt);
        applyDecision(decision, occurredAt);
    }

    void cancel(LocalDateTime occurredAt) {
        if (status == WorkflowNodeStatus.WAITING || status == WorkflowNodeStatus.PENDING) {
            tasks.forEach(task -> task.cancel(occurredAt));
            status = WorkflowNodeStatus.CANCELLED;
            actedAt = occurredAt;
        }
    }

    private void requirePending() {
        if (status != WorkflowNodeStatus.PENDING) {
            throw new InvalidWorkflowTransitionException("Only the pending workflow node can be handled");
        }
    }

    private void validateTaskState() {
        switch (status) {
            case PENDING -> validatePendingTasks();
            case APPROVED -> {
                if (!matchesApprovedOutcome()) {
                    throw new IllegalArgumentException("Node and task states must agree: approved node requires an approved task");
                }
            }
            case REJECTED -> {
                if (!matchesRejectedOutcome()) {
                    throw new IllegalArgumentException("Node and task states must agree: rejected node requires a rejected task");
                }
            }
            case SKIPPED -> {
                if (!tasks.isEmpty()) {
                    throw new IllegalArgumentException("A skipped node cannot have an approval task");
                }
            }
            case CANCELLED -> {
                if (tasks.stream().anyMatch(task -> task.status() == WorkflowTaskStatus.PENDING)) {
                    throw new IllegalArgumentException("A cancelled node task must also be cancelled");
                }
            }
            case WAITING -> {
                if (!conditionResultSnapshot || !tasks.isEmpty()) {
                    throw new IllegalArgumentException("A waiting node must be applicable and have no task");
                }
            }
        }
    }

    private void validatePendingTasks() {
        if (tasks.isEmpty() || tasks.stream().noneMatch(task -> task.status() == WorkflowTaskStatus.PENDING)) {
            throw new IllegalArgumentException("A pending node must retain a pending task");
        }
        if (approvalMode == ApprovalMode.SINGLE && tasks.size() != 1) {
            throw new IllegalArgumentException("A SINGLE node must have exactly one task");
        }
    }

    private boolean matchesApprovedOutcome() {
        if (tasks.isEmpty() || tasks.stream().anyMatch(task -> task.status() == WorkflowTaskStatus.PENDING)) {
            return false;
        }
        return switch (approvalMode) {
            case SINGLE -> tasks.size() == 1 && tasks.getFirst().status() == WorkflowTaskStatus.APPROVED;
            case ALL -> tasks.stream().allMatch(task -> task.status() == WorkflowTaskStatus.APPROVED);
            case ANY_ONE -> tasks.stream().anyMatch(task -> task.status() == WorkflowTaskStatus.APPROVED);
        };
    }

    private boolean matchesRejectedOutcome() {
        if (tasks.isEmpty() || tasks.stream().anyMatch(task -> task.status() == WorkflowTaskStatus.PENDING)) {
            return false;
        }
        return switch (approvalMode) {
            case SINGLE -> tasks.size() == 1 && tasks.getFirst().status() == WorkflowTaskStatus.REJECTED;
            case ALL -> tasks.stream().anyMatch(task -> task.status() == WorkflowTaskStatus.REJECTED);
            case ANY_ONE -> tasks.stream().allMatch(task -> task.status() == WorkflowTaskStatus.REJECTED);
        };
    }

    private WorkflowTask requireActionableTask(long actorId) {
        return tasks.stream().filter(task -> task.assigneeId() == actorId && task.status() == WorkflowTaskStatus.PENDING)
                .findFirst().orElseThrow(() -> new InvalidWorkflowTransitionException("No pending task belongs to actor"));
    }

    private void applyDecision(WorkflowNodeDecision decision, LocalDateTime occurredAt) {
        decision.pendingTaskIdsToCancel().forEach(id -> tasks.stream().filter(task -> task.id().equals(id))
                .findFirst().orElseThrow().cancel(occurredAt));
        status = decision.targetStatus();
        if (status != WorkflowNodeStatus.PENDING) actedAt = occurredAt;
    }

    public Long id() { return id; }
    public Long instanceId() { return instanceId; }
    public int sequenceNo() { return sequenceNo; }
    public String nodeName() { return nodeName; }
    public ApprovalMode approvalMode() { return approvalMode; }
    public boolean conditionResultSnapshot() { return conditionResultSnapshot; }
    public String ruleSnapshot() { return ruleSnapshot; }
    public WorkflowNodeStatus status() { return status; }
    public Optional<WorkflowTask> task() { return tasks.size() == 1 ? Optional.of(tasks.getFirst()) : Optional.empty(); }
    public List<WorkflowTask> tasks() { return List.copyOf(tasks); }
    public LocalDateTime actedAt() { return actedAt; }
    public LocalDateTime createdAt() { return createdAt; }
}
