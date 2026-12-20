package edu.zju.approval.workflow.submission;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.draft.ApplicationDraftRepository;
import edu.zju.approval.workflow.definition.FixedWorkflowVersionReference;
import edu.zju.approval.workflow.definition.TemplateWorkflowVersionReference;
import edu.zju.approval.workflow.runtime.ApprovalAction;
import edu.zju.approval.workflow.runtime.IdempotencyStatus;
import edu.zju.approval.workflow.runtime.WorkflowInstanceStatus;
import edu.zju.approval.workflow.runtime.WorkflowNodeStatus;
import edu.zju.approval.workflow.snapshot.WorkflowSnapshotCodec;
import edu.zju.approval.workflow.write.CreateApprovalLogCommand;
import edu.zju.approval.workflow.write.CreateAssigneeSnapshotCommand;
import edu.zju.approval.workflow.write.CreateIdempotencyRecordCommand;
import edu.zju.approval.workflow.write.CreateWorkflowInstanceCommand;
import edu.zju.approval.workflow.write.CreateWorkflowNodeCommand;
import edu.zju.approval.workflow.write.CreateWorkflowTaskCommand;
import edu.zju.approval.workflow.write.LockedApplication;
import edu.zju.approval.workflow.write.LockedIdempotencyRecord;
import edu.zju.approval.workflow.write.WorkflowWriteMapper;
import edu.zju.approval.notification.NotificationPublisher;
import edu.zju.approval.notification.NotificationType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Objects;

import static edu.zju.approval.workflow.submission.WorkflowSubmissionException.Reason;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class WorkflowSubmissionService {
    public static final String OPERATION = "SUBMIT_APPLICATION";

    private final WorkflowWriteMapper mapper;
    private final ApplicationDraftRepository draftRepository;
    private final SubmissionDraftValidator draftValidator;
    private final WorkflowSubmissionPlanBuilder planBuilder;
    private final WorkflowSnapshotCodec snapshotCodec;
    private final ObjectMapper resultMapper;
    private final Clock clock;
    private final NotificationPublisher notifications;

    @Autowired
    public WorkflowSubmissionService(WorkflowWriteMapper mapper,
                                     ApplicationDraftRepository draftRepository,
                                     SubmissionDraftValidator draftValidator,
                                     WorkflowSubmissionPlanBuilder planBuilder,
                                     WorkflowSnapshotCodec snapshotCodec,
                                     ObjectMapper objectMapper, NotificationPublisher notifications) {
        this(mapper, draftRepository, draftValidator, planBuilder, snapshotCodec, objectMapper,
                Clock.systemUTC(), notifications);
    }

    public WorkflowSubmissionService(WorkflowWriteMapper mapper,
                              ApplicationDraftRepository draftRepository,
                              SubmissionDraftValidator draftValidator,
                              WorkflowSubmissionPlanBuilder planBuilder,
                              WorkflowSnapshotCodec snapshotCodec,
                              ObjectMapper objectMapper, Clock clock) {
        this(mapper, draftRepository, draftValidator, planBuilder, snapshotCodec, objectMapper,
                clock, NotificationPublisher.noop());
    }

    public WorkflowSubmissionService(WorkflowWriteMapper mapper,
                              ApplicationDraftRepository draftRepository,
                              SubmissionDraftValidator draftValidator,
                              WorkflowSubmissionPlanBuilder planBuilder,
                              WorkflowSnapshotCodec snapshotCodec,
                              ObjectMapper objectMapper, Clock clock,
                              NotificationPublisher notifications) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.draftRepository = Objects.requireNonNull(draftRepository, "draftRepository");
        this.draftValidator = Objects.requireNonNull(draftValidator, "draftValidator");
        this.planBuilder = Objects.requireNonNull(planBuilder, "planBuilder");
        this.snapshotCodec = Objects.requireNonNull(snapshotCodec, "snapshotCodec");
        this.resultMapper = Objects.requireNonNull(objectMapper, "objectMapper").copy()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.notifications = Objects.requireNonNull(notifications, "notifications");
    }

    @Transactional
    public SubmitApplicationResult submit(long actorId, SubmitApplicationCommand command) {
        if (actorId <= 0 || command == null) throw new IllegalArgumentException("actor and command are required");
        LockedApplication locked = mapper.lockApplication(command.applicationId())
                .orElseThrow(() -> new WorkflowSubmissionException(Reason.APPLICATION_NOT_FOUND,
                        "application not found: " + command.applicationId()));
        if (locked.applicantId() != actorId) {
            throw new WorkflowSubmissionException(Reason.ACTOR_NOT_APPLICANT,
                    "only the applicant may submit this application");
        }

        String requestHash = requestHash(command);
        var existing = mapper.lockIdempotencyRecord(actorId, OPERATION, command.idempotencyKey());
        if (existing.isPresent()) return replay(existing.orElseThrow(), command, requestHash);
        if (locked.status() != ApplicationStatus.DRAFT) {
            throw new WorkflowSubmissionException(Reason.APPLICATION_NOT_DRAFT,
                    "application is not a draft: " + locked.status());
        }
        if (locked.rowVersion() != command.expectedDraftVersion()) {
            throw new WorkflowSubmissionException(Reason.DRAFT_VERSION_CONFLICT,
                    "draft version does not match the locked application");
        }

        var draft = draftRepository.getDraft(command.applicationId());
        requireSameDraft(locked, draft.application().id(), draft.application().applicantId(),
                draft.application().departmentId(), draft.application().rowVersion(), draft.application().status());
        draftValidator.validate(draft);

        Instant submittedAt = clock.instant();
        LocalDateTime databaseTime = LocalDateTime.ofInstant(submittedAt, ZoneOffset.UTC);
        WorkflowSubmissionPlan plan = planBuilder.build(draft, submittedAt);

        var idempotency = new CreateIdempotencyRecordCommand(actorId, OPERATION,
                command.idempotencyKey(), command.applicationId(), command.expectedDraftVersion(), requestHash);
        int claimed = mapper.insertIdempotencyRecord(idempotency);
        requireGenerated(idempotency.getId(), "idempotency record");
        if (claimed != 1) return replay(mapper.lockIdempotencyRecord(actorId, OPERATION,
                command.idempotencyKey()).orElseThrow(() -> new WorkflowSubmissionException(
                Reason.PERSISTENCE_CONFLICT, "claimed idempotency record is missing")), command, requestHash);

        Long templateVersionId = null;
        String fixedVersionKey = null;
        switch (plan.definitionSnapshot().definition().versionReference()) {
            case FixedWorkflowVersionReference fixed -> fixedVersionKey = fixed.versionKey();
            case TemplateWorkflowVersionReference template -> templateVersionId = template.templateVersionId();
        }
        var instance = CreateWorkflowInstanceCommand.ready(command.applicationId(), templateVersionId,
                fixedVersionKey, plan.definitionSnapshot(), WorkflowInstanceStatus.PENDING, snapshotCodec);
        requireOne(mapper.insertWorkflowInstance(instance), "workflow instance");
        requireGenerated(instance.getId(), "workflow instance");

        long currentNodeId = 0;
        long currentTaskId = 0;
        for (var plannedNode : plan.nodes()) {
            WorkflowNodeStatus status = !plannedNode.applicable() ? WorkflowNodeStatus.SKIPPED
                    : plannedNode.firstApplicable() ? WorkflowNodeStatus.PENDING : WorkflowNodeStatus.WAITING;
            var node = CreateWorkflowNodeCommand.ready(instance.getId(), plannedNode.ruleSnapshot(),
                    status, snapshotCodec);
            requireOne(mapper.insertWorkflowNode(node), "workflow node");
            requireGenerated(node.getId(), "workflow node");
            if (!plannedNode.applicable()) continue;

            for (var approver : plannedNode.approvers()) {
                var assignee = new CreateAssigneeSnapshotCommand(node.getId(), approver);
                requireOne(mapper.insertAssigneeSnapshot(assignee), "assignee snapshot");
                requireGenerated(assignee.getId(), "assignee snapshot");
                if (!plannedNode.firstApplicable()) continue;
                var task = new CreateWorkflowTaskCommand(node.getId(), assignee.getId(),
                        approver.userId());
                requireOne(mapper.insertTask(task), "first workflow task");
                requireGenerated(task.getId(), "first workflow task");
                notifications.taskAssigned(approver.userId(), command.applicationId(), task.getId());
                currentNodeId = node.getId();
                if (currentTaskId == 0) currentTaskId = task.getId();
            }
        }
        if (currentNodeId <= 0 || currentTaskId <= 0) {
            throw new WorkflowSubmissionException(Reason.PERSISTENCE_CONFLICT,
                    "submission plan did not create the first node and task");
        }

        requireOne(mapper.updateWorkflowInstance(instance.getId(), WorkflowInstanceStatus.PENDING, 0,
                WorkflowInstanceStatus.PENDING, currentNodeId, null, databaseTime), "workflow current node");
        requireOne(mapper.updateApplicationStatus(command.applicationId(), ApplicationStatus.DRAFT,
                command.expectedDraftVersion(), ApplicationStatus.IN_APPROVAL, databaseTime, databaseTime),
                "application status");
        var result = new SubmitApplicationResult(command.applicationId(), instance.getId(), currentNodeId,
                currentTaskId, ApplicationStatus.IN_APPROVAL, submittedAt);
        requireOne(mapper.insertApprovalLog(new CreateApprovalLogCommand(command.applicationId(), instance.getId(), currentNodeId,
                currentTaskId, idempotency.getId(), actorId, ApprovalAction.SUBMIT, null, null, null,
                ApplicationStatus.IN_APPROVAL, command.idempotencyKey(), databaseTime)), "submission log");
        notifications.applicationEvent(actorId, command.applicationId(), NotificationType.APPLICATION_SUBMITTED,
                command.idempotencyKey());
        requireOne(mapper.completeIdempotencyRecord(idempotency.getId(), writeResult(result), databaseTime),
                "idempotency completion");
        return result;
    }

    private SubmitApplicationResult replay(LockedIdempotencyRecord record,
                                           SubmitApplicationCommand command, String requestHash) {
        if (record.resourceId() != command.applicationId()
                || !Objects.equals(record.draftVersion(), command.expectedDraftVersion())
                || !record.requestHash().equals(requestHash)) {
            throw new WorkflowSubmissionException(Reason.IDEMPOTENCY_CONFLICT,
                    "idempotency key is already bound to another submission command");
        }
        if (record.status() != IdempotencyStatus.SUCCEEDED || record.savedResult() == null) {
            throw new WorkflowSubmissionException(Reason.IDEMPOTENCY_IN_PROGRESS,
                    "idempotency record has no completed result");
        }
        try {
            var result = resultMapper.readValue(record.savedResult(), SubmitApplicationResult.class);
            if (result.applicationId() != command.applicationId()) {
                throw new IllegalArgumentException("saved result belongs to another application");
            }
            return result;
        } catch (Exception ex) {
            throw new WorkflowSubmissionException(Reason.IDEMPOTENCY_RESULT_INVALID,
                    "saved idempotency result cannot be read", ex);
        }
    }

    private String writeResult(SubmitApplicationResult result) {
        try {
            return resultMapper.writeValueAsString(result);
        } catch (Exception ex) {
            throw new WorkflowSubmissionException(Reason.IDEMPOTENCY_RESULT_INVALID,
                    "submission result cannot be serialized", ex);
        }
    }

    private static void requireSameDraft(LockedApplication locked, Long id, long applicantId,
                                         long departmentId, int rowVersion, ApplicationStatus status) {
        if (id == null || id != locked.id() || applicantId != locked.applicantId()
                || departmentId != locked.departmentId() || rowVersion != locked.rowVersion()
                || status != ApplicationStatus.DRAFT) {
            throw new WorkflowSubmissionException(Reason.DRAFT_CHANGED_DURING_SUBMISSION,
                    "draft aggregate differs from the locked application row");
        }
    }

    private static String requestHash(SubmitApplicationCommand command) {
        String canonical = OPERATION + "\n" + command.applicationId() + "\n" + command.expectedDraftVersion();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private static void requireOne(int affectedRows, String operation) {
        if (affectedRows != 1) {
            throw new WorkflowSubmissionException(Reason.PERSISTENCE_CONFLICT,
                    operation + " affected " + affectedRows + " rows");
        }
    }

    private static void requireGenerated(Long id, String resource) {
        if (id == null || id <= 0) {
            throw new WorkflowSubmissionException(Reason.PERSISTENCE_CONFLICT,
                    resource + " did not return a generated id");
        }
    }
}
