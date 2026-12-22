package edu.zju.approval.workflow.action;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.workflow.runtime.ApprovalAction;
import edu.zju.approval.workflow.runtime.IdempotencyStatus;
import edu.zju.approval.workflow.runtime.WorkflowInstanceStatus;
import edu.zju.approval.workflow.runtime.WorkflowNode;
import edu.zju.approval.workflow.runtime.WorkflowNodeStatus;
import edu.zju.approval.workflow.runtime.WorkflowTask;
import edu.zju.approval.workflow.runtime.WorkflowTaskStatus;
import edu.zju.approval.workflow.runtime.WorkflowNodeOutcomeAggregator;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;
import edu.zju.approval.workflow.write.CreateApprovalLogCommand;
import edu.zju.approval.workflow.write.CreateIdempotencyRecordCommand;
import edu.zju.approval.workflow.write.CreateWorkflowTaskCommand;
import edu.zju.approval.workflow.write.LockedApplication;
import edu.zju.approval.workflow.write.LockedIdempotencyRecord;
import edu.zju.approval.workflow.write.LockedWorkflowAssigneeSnapshot;
import edu.zju.approval.workflow.write.LockedWorkflowInstance;
import edu.zju.approval.workflow.write.LockedWorkflowNode;
import edu.zju.approval.workflow.write.LockedWorkflowTask;
import edu.zju.approval.workflow.write.SnapshotPersistenceState;
import edu.zju.approval.workflow.write.WorkflowTaskRelation;
import edu.zju.approval.workflow.write.WorkflowWriteMapper;
import edu.zju.approval.notification.NotificationPublisher;
import edu.zju.approval.notification.NotificationType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import edu.zju.approval.application.domain.ApplicationType;

import static edu.zju.approval.workflow.action.WorkflowTaskActionException.Reason;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class WorkflowTaskActionService {
    public static final String OPERATION = "ACT_ON_TASK";

    private final WorkflowWriteMapper mapper;
    private final WorkflowSnapshotCodec snapshotCodec;
    private final ObjectMapper resultMapper;
    private final Clock clock;
    private final NotificationPublisher notifications;

    @Autowired
    public WorkflowTaskActionService(WorkflowWriteMapper mapper, WorkflowSnapshotCodec snapshotCodec,
                                     ObjectMapper objectMapper, NotificationPublisher notifications) {
        this(mapper, snapshotCodec, objectMapper, Clock.systemUTC(), notifications);
    }

    WorkflowTaskActionService(WorkflowWriteMapper mapper, WorkflowSnapshotCodec snapshotCodec,
                              ObjectMapper objectMapper, Clock clock) {
        this(mapper, snapshotCodec, objectMapper, clock, NotificationPublisher.noop());
    }

    WorkflowTaskActionService(WorkflowWriteMapper mapper, WorkflowSnapshotCodec snapshotCodec,
                              ObjectMapper objectMapper, Clock clock,
                              NotificationPublisher notifications) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.snapshotCodec = Objects.requireNonNull(snapshotCodec, "snapshotCodec");
        this.resultMapper = Objects.requireNonNull(objectMapper, "objectMapper").copy()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.notifications = Objects.requireNonNull(notifications, "notifications");
    }

    @Transactional
    public ActOnTaskResult act(long actorId, ActOnTaskCommand command) {
        if (actorId <= 0 || command == null) throw new IllegalArgumentException("actor and command are required");

        WorkflowTaskRelation located = mapper.findTaskRelation(command.taskId())
                .orElseThrow(() -> failure(Reason.TASK_NOT_FOUND, "task was not found"));
        LockedApplication application = mapper.lockApplication(located.applicationId())
                .orElseThrow(() -> failure(Reason.RELATIONSHIP_CONFLICT, "task application is missing"));
        LockedWorkflowInstance instance = mapper.lockWorkflowInstanceByApplicationId(application.id())
                .orElseThrow(() -> failure(Reason.RELATIONSHIP_CONFLICT, "task workflow instance is missing"));
        List<LockedWorkflowNode> nodes = mapper.lockNodesByInstanceId(instance.id()).stream()
                .sorted(Comparator.comparingInt(LockedWorkflowNode::sequenceNo).thenComparingLong(LockedWorkflowNode::id))
                .toList();
        LockedWorkflowNode current = nodes.stream().filter(node -> node.id() == located.nodeId())
                .findFirst().orElseThrow(() -> failure(Reason.RELATIONSHIP_CONFLICT, "task node is missing"));
        List<LockedWorkflowTask> currentTasks = mapper.lockTasksByNodeId(current.id());
        LockedWorkflowTask task = currentTasks.stream().filter(item -> item.id() == command.taskId())
                .findFirst().orElseThrow(() -> failure(Reason.RELATIONSHIP_CONFLICT, "task relation changed"));

        requireRelation(located, application, instance, current, task);
        requireActor(actorId, application, task);
        String requestHash = requestHash(command);
        var existing = mapper.lockIdempotencyRecord(actorId, OPERATION, command.idempotencyKey());
        if (existing.isPresent()) return replay(existing.orElseThrow(), command, requestHash);
        requireActionable(application, instance, current, task, currentTasks);
        requireSnapshot(current);
        requireCurrentAssigneeSnapshot(current, task);

        Instant actedAt = clock.instant();
        LocalDateTime databaseTime = LocalDateTime.ofInstant(actedAt, ZoneOffset.UTC);
        var idempotency = new CreateIdempotencyRecordCommand(actorId, OPERATION,
                command.idempotencyKey(), task.id(), 0, requestHash);
        int claimed = mapper.insertIdempotencyRecord(idempotency);
        requireGenerated(idempotency.getId(), "idempotency record");
        if (claimed != 1) return replay(mapper.lockIdempotencyRecord(actorId, OPERATION,
                command.idempotencyKey()).orElseThrow(() -> failure(Reason.PERSISTENCE_CONFLICT,
                "claimed idempotency record is missing")), command, requestHash);
        WorkflowTaskStatus taskTarget = command.action() == TaskAction.APPROVE
                ? WorkflowTaskStatus.APPROVED : WorkflowTaskStatus.REJECTED;
        var decision = new WorkflowNodeOutcomeAggregator().decide(current.approvalMode(), current.status(),
                currentTasks.stream().map(WorkflowTaskActionService::runtimeTask).toList(),
                task.id(), taskTarget);
        WorkflowNodeStatus nodeTarget = decision.targetStatus();
        requireOne(mapper.updateTaskStatus(task.id(), current.id(), actorId, WorkflowTaskStatus.PENDING,
                taskTarget, command.comment(), databaseTime), "current task");
        for (Long cancelledTaskId : decision.pendingTaskIdsToCancel()) {
            requireOne(mapper.cancelTask(cancelledTaskId, current.id(), databaseTime),
                    "remaining current-node task cancellation");
        }
        if (nodeTarget != WorkflowNodeStatus.PENDING) {
            requireOne(mapper.updateNodeStatus(current.id(), instance.id(), WorkflowNodeStatus.PENDING,
                    nodeTarget, databaseTime), "current node");
        }

        Long nextNodeId = null;
        Long nextTaskId = null;
        ApplicationStatus resultStatus;
        if (nodeTarget == WorkflowNodeStatus.PENDING) {
            resultStatus = ApplicationStatus.IN_APPROVAL;
        } else if (nodeTarget == WorkflowNodeStatus.REJECTED) {
            cancelWaitingNodes(instance.id(), nodes, current, databaseTime);
            requireOne(mapper.updateWorkflowInstance(instance.id(), WorkflowInstanceStatus.PENDING,
                    instance.rowVersion(), WorkflowInstanceStatus.REJECTED, null, databaseTime, databaseTime),
                    "rejected workflow instance");
            requireOne(mapper.updateApplicationStatus(application.id(), ApplicationStatus.IN_APPROVAL,
                    application.rowVersion(), ApplicationStatus.REJECTED, application.submittedAt(), databaseTime),
                    "rejected application");
            resultStatus = ApplicationStatus.REJECTED;
        } else {
            LockedWorkflowNode next = nodes.stream()
                    .filter(node -> node.sequenceNo() > current.sequenceNo())
                    .filter(node -> node.status() == WorkflowNodeStatus.WAITING)
                    .findFirst().orElse(null);
            if (next == null) {
                requireOne(mapper.updateWorkflowInstance(instance.id(), WorkflowInstanceStatus.PENDING,
                        instance.rowVersion(), WorkflowInstanceStatus.APPROVED, null, databaseTime, databaseTime),
                        "approved workflow instance");
                requireOne(mapper.updateApplicationStatus(application.id(), ApplicationStatus.IN_APPROVAL,
                        application.rowVersion(), ApplicationStatus.APPROVED, application.submittedAt(), databaseTime),
                        "approved application");
                resultStatus = ApplicationStatus.APPROVED;
            } else {
                var assignees = requireNextAssigneeSnapshots(next);
                if (!mapper.lockTasksByNodeId(next.id()).isEmpty()) {
                    throw failure(Reason.NEXT_TASK_ALREADY_EXISTS, "next node already has a task");
                }
                for (var assignee : assignees) {
                    validateActivationContract(next, assignee, databaseTime);
                    var nextTask = new CreateWorkflowTaskCommand(next.id(), assignee.id(), assignee.assigneeId());
                    requireOne(mapper.insertTask(nextTask), "next workflow task");
                    requireGenerated(nextTask.getId(), "next workflow task");
                    notifications.taskAssigned(assignee.assigneeId(), application.id(), nextTask.getId());
                    if (nextTaskId == null) nextTaskId = nextTask.getId();
                }
                requireOne(mapper.updateNodeStatus(next.id(), instance.id(), WorkflowNodeStatus.WAITING,
                        WorkflowNodeStatus.PENDING, null), "next workflow node activation");
                requireOne(mapper.updateWorkflowInstance(instance.id(), WorkflowInstanceStatus.PENDING,
                        instance.rowVersion(), WorkflowInstanceStatus.PENDING, next.id(), null, databaseTime),
                        "workflow current node advancement");
                nextNodeId = next.id();
                resultStatus = ApplicationStatus.IN_APPROVAL;
            }
        }

        var result = new ActOnTaskResult(application.id(), instance.id(), current.id(), task.id(),
                command.action(), taskTarget, resultStatus, nextNodeId, nextTaskId, actedAt);
        requireOne(mapper.insertApprovalLog(new CreateApprovalLogCommand(application.id(), instance.id(), current.id(), task.id(),
                idempotency.getId(), actorId, ApprovalAction.valueOf(command.action().name()), command.comment(),
                null, null, resultStatus, command.idempotencyKey(), databaseTime)), "approval log");
        if (task.delegationId() != null) {
            requireOne(mapper.insertDelegatedApprovalAudit(idempotency.getId(), task.delegationId(),
                    task.initialAssigneeId(), actorId), "delegated approval audit");
            notifications.applicationEvent(task.initialAssigneeId(), application.id(),
                    NotificationType.DELEGATED_APPROVAL_COMPLETED, command.idempotencyKey());
        }
        if (resultStatus == ApplicationStatus.REJECTED) {
            notifications.applicationEvent(application.applicantId(), application.id(),
                    NotificationType.APPLICATION_REJECTED, command.idempotencyKey());
        } else if (resultStatus == ApplicationStatus.APPROVED) {
            notifications.applicationEvent(application.applicantId(), application.id(),
                    NotificationType.APPLICATION_APPROVED, command.idempotencyKey());
        }
        requireOne(mapper.completeIdempotencyRecord(idempotency.getId(), writeResult(result), databaseTime),
                "idempotency completion");
        return result;
    }

    @Transactional(readOnly = true)
    public PendingTaskPage pending(long actorId, int page, int size) {
        return pending(actorId, page, size, null, null, null, null, null);
    }

    @Transactional(readOnly = true)
    public PendingTaskPage pending(long actorId, int page, int size, String typeValue,
                                   String applicantValue, String keywordValue,
                                   LocalDate createdFrom, LocalDate createdTo) {
        if (actorId <= 0 || page < 0 || size < 1 || size > 100) {
            throw failure(Reason.INVALID_QUERY, "pending task page is invalid");
        }
        ApplicationType type = parseType(typeValue);
        String applicant = keyword(applicantValue, "applicant");
        String keyword = keyword(keywordValue, "task");
        DateRange range = dateRange(createdFrom, createdTo, "task creation");
        long offset = Math.multiplyExact((long) page, size);
        return new PendingTaskPage(mapper.findPendingTasks(actorId, type, applicant, keyword,
                        range.from(), range.toExclusive(), size, offset),
                mapper.countPendingTasks(actorId, type, applicant, keyword,
                        range.from(), range.toExclusive()), page, size);
    }

    @Transactional(readOnly = true)
    public HandledTaskPage completed(long actorId, int page, int size, String typeValue,
                                     String resultValue, String keywordValue,
                                     LocalDate actedFrom, LocalDate actedTo) {
        if (actorId <= 0 || page < 0 || size < 1 || size > 100) {
            throw failure(Reason.INVALID_QUERY, "completed task page is invalid");
        }
        ApplicationType type = parseType(typeValue);
        WorkflowTaskStatus result = parseHandledResult(resultValue);
        String keyword = keyword(keywordValue, "task");
        DateRange range = dateRange(actedFrom, actedTo, "task action");
        long offset = Math.multiplyExact((long) page, size);
        return new HandledTaskPage(mapper.findHandledTasks(actorId, type, result, keyword,
                        range.from(), range.toExclusive(), size, offset),
                mapper.countHandledTasks(actorId, type, result, keyword,
                        range.from(), range.toExclusive()), page, size);
    }

    private static ApplicationType parseType(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return ApplicationType.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw failure(Reason.INVALID_QUERY, "application type is invalid");
        }
    }

    private static WorkflowTaskStatus parseHandledResult(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            WorkflowTaskStatus result = WorkflowTaskStatus.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
            if (result != WorkflowTaskStatus.APPROVED && result != WorkflowTaskStatus.REJECTED) {
                throw failure(Reason.INVALID_QUERY, "handled result must be APPROVED or REJECTED");
            }
            return result;
        } catch (IllegalArgumentException exception) {
            throw failure(Reason.INVALID_QUERY, "handled result is invalid");
        }
    }

    private static String keyword(String value, String label) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.length() > 200) {
            throw failure(Reason.INVALID_QUERY, label + " keyword is too long");
        }
        return normalized;
    }

    private static DateRange dateRange(LocalDate from, LocalDate to, String label) {
        if ((from == null) != (to == null)) {
            throw failure(Reason.INVALID_QUERY, label + " date range requires both boundaries");
        }
        if (from == null) return new DateRange(null, null);
        if (from.isAfter(to)) throw failure(Reason.INVALID_QUERY, label + " date range is reversed");
        return new DateRange(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }

    private record DateRange(LocalDateTime from, LocalDateTime toExclusive) { }

    private void cancelWaitingNodes(long instanceId, List<LockedWorkflowNode> nodes, LockedWorkflowNode current,
                                    LocalDateTime occurredAt) {
        for (LockedWorkflowNode node : nodes) {
            if (node.sequenceNo() <= current.sequenceNo() || node.status() == WorkflowNodeStatus.SKIPPED) continue;
            if (node.status() != WorkflowNodeStatus.WAITING || !mapper.lockTasksByNodeId(node.id()).isEmpty()) {
                throw failure(Reason.RELATIONSHIP_CONFLICT, "unfinished workflow path is inconsistent");
            }
            requireOne(mapper.updateNodeStatus(node.id(), instanceId, WorkflowNodeStatus.WAITING,
                    WorkflowNodeStatus.CANCELLED, occurredAt), "waiting node cancellation");
        }
    }

    private void validateActivationContract(LockedWorkflowNode next,
                                            LockedWorkflowAssigneeSnapshot assignee,
                                            LocalDateTime occurredAt) {
        requireSnapshot(next);
        var task = new WorkflowTask(null, next.id(), assignee.id(), assignee.assigneeId(),
                assignee.assigneeId(), WorkflowTaskStatus.PENDING, null, null, null,
                occurredAt, occurredAt);
        var node = new WorkflowNode(next.id(), next.instanceId(), next.sequenceNo(), next.nodeName(),
                next.approvalMode(), next.conditionResultSnapshot(), next.ruleSnapshot(), next.status(),
                List.of(), next.actedAt(), occurredAt);
        node.activate(task);
    }

    private void requireSnapshot(LockedWorkflowNode node) {
        if (node.ruleSnapshotState() != SnapshotPersistenceState.READY) {
            throw failure(Reason.SNAPSHOT_INVALID, "workflow node rule snapshot is not ready");
        }
        try {
            var snapshot = snapshotCodec.readRule(node.ruleSnapshot());
            if (!snapshot.conditionResult() || snapshot.node().sequenceNo() != node.sequenceNo()
                    || !snapshot.node().nodeName().equals(node.nodeName())
                    || snapshot.node().approvalMode() != node.approvalMode()
                    || !snapshot.nodeDefinitionHash().equals(node.nodeDefinitionHash())) {
                throw failure(Reason.SNAPSHOT_INVALID, "workflow node differs from its frozen rule snapshot");
            }
        } catch (WorkflowTaskActionException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new WorkflowTaskActionException(Reason.SNAPSHOT_INVALID,
                    "workflow node rule snapshot cannot be verified", ex);
        }
    }

    private List<LockedWorkflowAssigneeSnapshot> requireNextAssigneeSnapshots(LockedWorkflowNode node) {
        List<LockedWorkflowAssigneeSnapshot> snapshots = mapper.lockAssigneeSnapshotsByNodeId(node.id());
        int minimum = node.approvalMode() == edu.zju.approval.workflow.runtime.ApprovalMode.SINGLE ? 1 : 2;
        if (snapshots.size() < minimum
                || (node.approvalMode() == edu.zju.approval.workflow.runtime.ApprovalMode.SINGLE
                && snapshots.size() != 1)) {
            throw failure(Reason.ASSIGNEE_SNAPSHOT_INVALID,
                    "next node assignee cardinality does not match its approval mode");
        }
        return snapshots.stream().sorted(Comparator.comparingInt(
                LockedWorkflowAssigneeSnapshot::assigneeSequenceNo)).toList();
    }

    private void requireCurrentAssigneeSnapshot(LockedWorkflowNode node, LockedWorkflowTask task) {
        List<LockedWorkflowAssigneeSnapshot> snapshots = mapper.lockAssigneeSnapshotsByNodeId(node.id());
        boolean match = snapshots.stream().anyMatch(snapshot -> snapshot.id() == task.assigneeSnapshotId()
                && snapshot.assigneeId() == task.initialAssigneeId());
        if (!match || snapshots.size() != mapper.lockTasksByNodeId(node.id()).size()) {
            throw failure(Reason.ASSIGNEE_SNAPSHOT_INVALID, "current task does not match its frozen assignee snapshot");
        }
    }

    private static WorkflowTask runtimeTask(LockedWorkflowTask task) {
        return new WorkflowTask(task.id(), task.nodeId(), task.assigneeSnapshotId(),
                task.initialAssigneeId(), task.assigneeId(), task.status(), task.opinion(),
                task.actedAt(), task.transferredFromId(), task.createdAt(), task.updatedAt());
    }

    private static void requireRelation(WorkflowTaskRelation located, LockedApplication application,
                                        LockedWorkflowInstance instance, LockedWorkflowNode node,
                                        LockedWorkflowTask task) {
        if (located.applicationId() != application.id() || located.instanceId() != instance.id()
                || instance.applicationId() != application.id() || located.nodeId() != node.id()
                || node.instanceId() != instance.id() || located.taskId() != task.id()
                || task.nodeId() != node.id()) {
            throw failure(Reason.RELATIONSHIP_CONFLICT, "task relationship chain changed while locking");
        }
    }

    private static void requireActor(long actorId, LockedApplication application, LockedWorkflowTask task) {
        if (task.assigneeId() != actorId) {
            throw failure(Reason.ACTOR_NOT_ASSIGNEE, "only the current task assignee may act");
        }
        if (application.applicantId() == actorId) {
            throw failure(Reason.SELF_APPROVAL_FORBIDDEN, "an applicant cannot approve their own application");
        }
    }

    private static void requireActionable(LockedApplication application, LockedWorkflowInstance instance,
                                          LockedWorkflowNode node, LockedWorkflowTask task,
                                          List<LockedWorkflowTask> tasks) {
        if (application.status() != ApplicationStatus.IN_APPROVAL
                || instance.status() != WorkflowInstanceStatus.PENDING) {
            throw failure(Reason.WORKFLOW_NOT_PENDING, "application workflow is not pending");
        }
        if (!Objects.equals(instance.currentNodeId(), node.id()) || node.status() != WorkflowNodeStatus.PENDING
                || task.status() != WorkflowTaskStatus.PENDING || tasks.isEmpty()) {
            throw failure(Reason.TASK_NOT_ACTIONABLE, "task is not a current pending task");
        }
    }

    private ActOnTaskResult replay(LockedIdempotencyRecord record, ActOnTaskCommand command, String hash) {
        if (record.resourceId() != command.taskId() || !record.requestHash().equals(hash)) {
            throw failure(Reason.IDEMPOTENCY_CONFLICT,
                    "idempotency key is already bound to another task action");
        }
        if (record.status() != IdempotencyStatus.SUCCEEDED || record.savedResult() == null) {
            throw failure(Reason.IDEMPOTENCY_IN_PROGRESS, "idempotency record has no completed result");
        }
        try {
            ActOnTaskResult result = resultMapper.readValue(record.savedResult(), ActOnTaskResult.class);
            if (result.taskId() != command.taskId() || result.action() != command.action()) {
                throw new IllegalArgumentException("saved result belongs to another task action");
            }
            return result;
        } catch (Exception ex) {
            throw new WorkflowTaskActionException(Reason.IDEMPOTENCY_RESULT_INVALID,
                    "saved task action result cannot be read", ex);
        }
    }

    private String writeResult(ActOnTaskResult result) {
        try {
            return resultMapper.writeValueAsString(result);
        } catch (Exception ex) {
            throw new WorkflowTaskActionException(Reason.IDEMPOTENCY_RESULT_INVALID,
                    "task action result cannot be serialized", ex);
        }
    }

    private static String requestHash(ActOnTaskCommand command) {
        String canonical = OPERATION + "\n" + command.taskId() + "\n" + command.action()
                + "\n" + Objects.toString(command.comment(), "");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private static void requireOne(int affected, String operation) {
        if (affected != 1) throw failure(Reason.PERSISTENCE_CONFLICT, operation + " affected " + affected + " rows");
    }

    private static void requireGenerated(Long id, String operation) {
        if (id == null || id <= 0) throw failure(Reason.PERSISTENCE_CONFLICT, operation + " did not return an id");
    }

    private static WorkflowTaskActionException failure(Reason reason, String message) {
        return new WorkflowTaskActionException(reason, message);
    }
}
