package edu.zju.approval.config;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.draft.ApplicationDraftRepository;
import edu.zju.approval.workflow.definition.FixedWorkflowVersionReference;
import edu.zju.approval.workflow.definition.TemplateWorkflowVersionReference;
import edu.zju.approval.workflow.runtime.ApprovalAction;
import edu.zju.approval.workflow.runtime.WorkflowInstanceStatus;
import edu.zju.approval.workflow.runtime.WorkflowNodeStatus;
import edu.zju.approval.workflow.runtime.WorkflowTaskStatus;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;
import edu.zju.approval.workflow.submission.WorkflowSubmissionPlanBuilder;
import edu.zju.approval.workflow.write.CreateApprovalLogCommand;
import edu.zju.approval.workflow.write.CreateAssigneeSnapshotCommand;
import edu.zju.approval.workflow.write.CreateIdempotencyRecordCommand;
import edu.zju.approval.workflow.write.CreateWorkflowInstanceCommand;
import edu.zju.approval.workflow.write.CreateWorkflowNodeCommand;
import edu.zju.approval.workflow.write.CreateWorkflowTaskCommand;
import edu.zju.approval.workflow.write.WorkflowWriteMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

@Component
@Profile("acceptance")
@ConditionalOnProperty(name = "app.acceptance-seed.enabled", havingValue = "true")
final class AcceptanceWorkflowEvidenceSeeder {
    private static final String IDEMPOTENCY_OPERATION = "ACCEPTANCE_EVIDENCE";
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final JdbcTemplate jdbc;
    private final ApplicationDraftRepository drafts;
    private final WorkflowSubmissionPlanBuilder planBuilder;
    private final WorkflowSnapshotCodec snapshotCodec;
    private final WorkflowWriteMapper mapper;

    AcceptanceWorkflowEvidenceSeeder(
            JdbcTemplate jdbc,
            ApplicationDraftRepository drafts,
            WorkflowSubmissionPlanBuilder planBuilder,
            WorkflowSnapshotCodec snapshotCodec,
            WorkflowWriteMapper mapper) {
        this.jdbc = jdbc;
        this.drafts = drafts;
        this.planBuilder = planBuilder;
        this.snapshotCodec = snapshotCodec;
        this.mapper = mapper;
    }

    void seed(long applicationId, AcceptanceDepartmentStatisticsFixture.Application fixture) {
        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM workflow_instances WHERE application_id=?",
                Integer.class,
                applicationId);
        if (existing != null && existing > 0) {
            return;
        }

        var effectiveAt = fixture.submittedAt().atZone(BUSINESS_ZONE).toInstant();
        jdbc.queryForObject(
                "SELECT id FROM applications WHERE id=? FOR UPDATE",
                Long.class,
                applicationId);
        requireOne(jdbc.update(
                "UPDATE applications SET status='DRAFT',submitted_at=NULL WHERE id=? AND status=?",
                applicationId,
                fixture.status()), "temporary acceptance draft state");
        var draft = drafts.getDraft(applicationId);
        requireOne(jdbc.update(
                "UPDATE applications SET status=?,submitted_at=? WHERE id=? AND status='DRAFT'",
                fixture.status(),
                fixture.submittedAt(),
                applicationId), "restored acceptance application state");
        var plan = planBuilder.build(draft, effectiveAt);
        Long templateVersionId = null;
        String fixedVersionKey = null;
        switch (plan.definitionSnapshot().definition().versionReference()) {
            case FixedWorkflowVersionReference fixed -> fixedVersionKey = fixed.versionKey();
            case TemplateWorkflowVersionReference template -> templateVersionId = template.templateVersionId();
        }

        var instance = CreateWorkflowInstanceCommand.ready(
                applicationId,
                templateVersionId,
                fixedVersionKey,
                plan.definitionSnapshot(),
                WorkflowInstanceStatus.PENDING,
                snapshotCodec);
        requireOne(mapper.insertWorkflowInstance(instance), "workflow instance");
        requireId(instance.getId(), "workflow instance");

        List<NodeEvidence> nodes = new ArrayList<>();
        for (var planned : plan.nodes()) {
            WorkflowNodeStatus initialStatus = !planned.applicable()
                    ? WorkflowNodeStatus.SKIPPED
                    : planned.firstApplicable() ? WorkflowNodeStatus.PENDING : WorkflowNodeStatus.WAITING;
            var node = CreateWorkflowNodeCommand.ready(
                    instance.getId(), planned.ruleSnapshot(), initialStatus, snapshotCodec);
            requireOne(mapper.insertWorkflowNode(node), "workflow node");
            requireId(node.getId(), "workflow node");

            List<TaskEvidence> tasks = new ArrayList<>();
            for (var approver : planned.approvers()) {
                var assignee = new CreateAssigneeSnapshotCommand(node.getId(), approver);
                requireOne(mapper.insertAssigneeSnapshot(assignee), "assignee snapshot");
                requireId(assignee.getId(), "assignee snapshot");
                if (planned.firstApplicable() || "APPROVED".equals(fixture.status())) {
                    var task = new CreateWorkflowTaskCommand(node.getId(), assignee.getId(), approver.userId());
                    requireOne(mapper.insertTask(task), "workflow task");
                    requireId(task.getId(), "workflow task");
                    tasks.add(new TaskEvidence(task.getId(), approver.userId()));
                }
            }
            nodes.add(new NodeEvidence(node.getId(), initialStatus, planned.applicable(), tasks));
        }

        NodeEvidence current = nodes.stream()
                .filter(node -> node.initialStatus() == WorkflowNodeStatus.PENDING)
                .findFirst()
                .orElseThrow();
        TaskEvidence currentTask = current.tasks().stream().findFirst().orElseThrow();
        requireOne(mapper.updateWorkflowInstance(
                instance.getId(), WorkflowInstanceStatus.PENDING, 0,
                WorkflowInstanceStatus.PENDING, current.nodeId(), null, fixture.submittedAt()),
                "workflow current node");

        long submitRecord = idempotency(
                fixture.applicantId(), applicationId, "acceptance-submit-" + applicationId,
                fixture.submittedAt());
        requireOne(mapper.insertApprovalLog(new CreateApprovalLogCommand(
                applicationId,
                instance.getId(),
                current.nodeId(),
                currentTask.taskId(),
                submitRecord,
                fixture.applicantId(),
                ApprovalAction.SUBMIT,
                null,
                null,
                null,
                ApplicationStatus.IN_APPROVAL,
                "acceptance-submit-" + applicationId,
                fixture.submittedAt())), "submission history");

        switch (fixture.status()) {
            case "IN_APPROVAL" -> {
                return;
            }
            case "APPROVED" -> approve(applicationId, instance.getId(), fixture, nodes);
            case "REJECTED" -> reject(applicationId, instance.getId(), fixture, nodes, current, currentTask);
            case "WITHDRAWN" -> withdraw(applicationId, instance.getId(), fixture, nodes, current, currentTask);
            default -> throw new IllegalStateException("Unsupported acceptance workflow state: " + fixture.status());
        }
    }

    private void approve(
            long applicationId,
            long instanceId,
            AcceptanceDepartmentStatisticsFixture.Application fixture,
            List<NodeEvidence> nodes) {
        var applicable = nodes.stream().filter(NodeEvidence::applicable).toList();
        for (int index = 0; index < applicable.size(); index++) {
            NodeEvidence node = applicable.get(index);
            var actedAt = fixture.submittedAt().plusMinutes(index + 1L);
            requireOne(mapper.updateNodeStatus(
                    node.nodeId(), instanceId, node.initialStatus(), WorkflowNodeStatus.APPROVED, actedAt),
                    "approved workflow node");
            for (TaskEvidence task : node.tasks()) {
                requireOne(mapper.updateTaskStatus(
                        task.taskId(), node.nodeId(), task.assigneeId(), WorkflowTaskStatus.PENDING,
                        WorkflowTaskStatus.APPROVED, "验收数据：审批通过", actedAt),
                        "approved workflow task");
                boolean finalApproval = index == applicable.size() - 1;
                long record = idempotency(
                        task.assigneeId(), task.taskId(),
                        "acceptance-approve-" + applicationId + "-" + task.taskId(), actedAt);
                requireOne(mapper.insertApprovalLog(new CreateApprovalLogCommand(
                        applicationId,
                        instanceId,
                        node.nodeId(),
                        task.taskId(),
                        record,
                        task.assigneeId(),
                        ApprovalAction.APPROVE,
                        "验收数据：审批通过",
                        null,
                        null,
                        finalApproval ? ApplicationStatus.APPROVED : ApplicationStatus.IN_APPROVAL,
                        "acceptance-approve-" + applicationId + "-" + task.taskId(),
                        actedAt)), "approval history");
            }
        }
        var completedAt = fixture.submittedAt().plusMinutes(applicable.size() + 1L);
        requireOne(mapper.updateWorkflowInstance(
                instanceId, WorkflowInstanceStatus.PENDING, 1,
                WorkflowInstanceStatus.APPROVED, null, completedAt, completedAt),
                "approved workflow instance");
    }

    private void reject(
            long applicationId,
            long instanceId,
            AcceptanceDepartmentStatisticsFixture.Application fixture,
            List<NodeEvidence> nodes,
            NodeEvidence current,
            TaskEvidence currentTask) {
        var actedAt = fixture.submittedAt().plusMinutes(1);
        requireOne(mapper.updateTaskStatus(
                currentTask.taskId(), current.nodeId(), currentTask.assigneeId(), WorkflowTaskStatus.PENDING,
                WorkflowTaskStatus.REJECTED, "验收数据：费用依据不足，请补充后重新提交", actedAt),
                "rejected workflow task");
        requireOne(mapper.updateNodeStatus(
                current.nodeId(), instanceId, WorkflowNodeStatus.PENDING, WorkflowNodeStatus.REJECTED, actedAt),
                "rejected workflow node");
        cancelWaitingNodes(instanceId, nodes, actedAt);
        requireOne(mapper.updateWorkflowInstance(
                instanceId, WorkflowInstanceStatus.PENDING, 1,
                WorkflowInstanceStatus.REJECTED, null, actedAt, actedAt),
                "rejected workflow instance");
        long record = idempotency(
                currentTask.assigneeId(), currentTask.taskId(),
                "acceptance-reject-" + applicationId, actedAt);
        requireOne(mapper.insertApprovalLog(new CreateApprovalLogCommand(
                applicationId,
                instanceId,
                current.nodeId(),
                currentTask.taskId(),
                record,
                currentTask.assigneeId(),
                ApprovalAction.REJECT,
                "验收数据：费用依据不足，请补充后重新提交",
                null,
                null,
                ApplicationStatus.REJECTED,
                "acceptance-reject-" + applicationId,
                actedAt)), "rejection history");
    }

    private void withdraw(
            long applicationId,
            long instanceId,
            AcceptanceDepartmentStatisticsFixture.Application fixture,
            List<NodeEvidence> nodes,
            NodeEvidence current,
            TaskEvidence currentTask) {
        var actedAt = fixture.submittedAt().plusMinutes(1);
        requireOne(mapper.cancelTask(currentTask.taskId(), current.nodeId(), actedAt), "withdrawn workflow task");
        requireOne(mapper.updateNodeStatus(
                current.nodeId(), instanceId, WorkflowNodeStatus.PENDING, WorkflowNodeStatus.CANCELLED, actedAt),
                "withdrawn workflow node");
        cancelWaitingNodes(instanceId, nodes, actedAt);
        requireOne(mapper.updateWorkflowInstance(
                instanceId, WorkflowInstanceStatus.PENDING, 1,
                WorkflowInstanceStatus.WITHDRAWN, null, actedAt, actedAt),
                "withdrawn workflow instance");
        long record = idempotency(
                fixture.applicantId(), applicationId,
                "acceptance-withdraw-" + applicationId, actedAt);
        requireOne(mapper.insertApprovalLog(new CreateApprovalLogCommand(
                applicationId,
                instanceId,
                current.nodeId(),
                currentTask.taskId(),
                record,
                fixture.applicantId(),
                ApprovalAction.WITHDRAW,
                null,
                null,
                null,
                ApplicationStatus.WITHDRAWN,
                "acceptance-withdraw-" + applicationId,
                actedAt)), "withdrawal history");
    }

    private void cancelWaitingNodes(long instanceId, List<NodeEvidence> nodes, java.time.LocalDateTime actedAt) {
        for (NodeEvidence node : nodes) {
            if (node.initialStatus() == WorkflowNodeStatus.WAITING) {
                requireOne(mapper.updateNodeStatus(
                        node.nodeId(), instanceId, WorkflowNodeStatus.WAITING,
                        WorkflowNodeStatus.CANCELLED, actedAt), "cancelled waiting node");
            }
        }
    }

    private long idempotency(
            long actorId,
            long resourceId,
            String requestKey,
            java.time.LocalDateTime completedAt) {
        var command = new CreateIdempotencyRecordCommand(
                actorId,
                IDEMPOTENCY_OPERATION,
                requestKey,
                resourceId,
                0,
                sha256(requestKey));
        requireOne(mapper.insertIdempotencyRecord(command), "idempotency record");
        requireId(command.getId(), "idempotency record");
        requireOne(mapper.completeIdempotencyRecord(command.getId(), "{}", completedAt),
                "idempotency completion");
        return command.getId();
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void requireOne(int changed, String target) {
        if (changed != 1) {
            throw new IllegalStateException("Acceptance evidence could not create " + target);
        }
    }

    private static void requireId(Long id, String target) {
        if (id == null || id <= 0) {
            throw new IllegalStateException("Acceptance evidence did not generate " + target + " id");
        }
    }

    private record TaskEvidence(long taskId, long assigneeId) {
    }

    private record NodeEvidence(
            long nodeId,
            WorkflowNodeStatus initialStatus,
            boolean applicable,
            List<TaskEvidence> tasks) {
        private NodeEvidence {
            tasks = List.copyOf(tasks);
        }
    }
}
