package edu.zju.approval.application.web;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.attachment.AttachmentService;
import edu.zju.approval.notification.NotificationPublisher;
import edu.zju.approval.notification.NotificationType;
import edu.zju.approval.auth.AuthenticatedUser;
import edu.zju.approval.workflow.runtime.ApprovalAction;
import edu.zju.approval.workflow.runtime.IdempotencyStatus;
import edu.zju.approval.workflow.runtime.WorkflowInstanceStatus;
import edu.zju.approval.workflow.runtime.WorkflowNodeStatus;
import edu.zju.approval.workflow.runtime.WorkflowTaskStatus;
import edu.zju.approval.workflow.write.CreateApprovalLogCommand;
import edu.zju.approval.workflow.write.CreateIdempotencyRecordCommand;
import edu.zju.approval.workflow.write.LockedApplication;
import edu.zju.approval.workflow.write.LockedIdempotencyRecord;
import edu.zju.approval.workflow.write.LockedWorkflowNode;
import edu.zju.approval.workflow.write.LockedWorkflowTask;
import edu.zju.approval.workflow.write.WorkflowWriteMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static edu.zju.approval.application.web.ApplicationPortalException.Reason;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class ApplicationLifecycleService {
    static final String WITHDRAW_OPERATION = "WITHDRAW_APPLICATION";
    private static final Set<ApplicationStatus> COPYABLE = Set.of(
            ApplicationStatus.APPROVED, ApplicationStatus.REJECTED, ApplicationStatus.WITHDRAWN);

    private final ApplicationPortalMapper mapper;
    private final WorkflowWriteMapper workflowMapper;
    private final ObjectMapper resultMapper;
    private final Clock clock;
    private final AttachmentService attachmentService;
    private final NotificationPublisher notifications;

    public ApplicationLifecycleService(ApplicationPortalMapper mapper, WorkflowWriteMapper workflowMapper,
                                       ObjectMapper objectMapper) {
        this(mapper, workflowMapper, objectMapper, Clock.systemUTC(), null, NotificationPublisher.noop());
    }

    @Autowired
    public ApplicationLifecycleService(ApplicationPortalMapper mapper, WorkflowWriteMapper workflowMapper,
                                       ObjectMapper objectMapper, AttachmentService attachmentService,
                                       NotificationPublisher notifications) {
        this(mapper, workflowMapper, objectMapper, Clock.systemUTC(), attachmentService, notifications);
    }

    ApplicationLifecycleService(ApplicationPortalMapper mapper, WorkflowWriteMapper workflowMapper,
                                ObjectMapper objectMapper, Clock clock) {
        this(mapper, workflowMapper, objectMapper, clock, null, NotificationPublisher.noop());
    }

    ApplicationLifecycleService(ApplicationPortalMapper mapper, WorkflowWriteMapper workflowMapper,
                                ObjectMapper objectMapper, Clock clock, AttachmentService attachmentService) {
        this(mapper, workflowMapper, objectMapper, clock, attachmentService, NotificationPublisher.noop());
    }

    ApplicationLifecycleService(ApplicationPortalMapper mapper, WorkflowWriteMapper workflowMapper,
                                 ObjectMapper objectMapper, Clock clock, AttachmentService attachmentService,
                                 NotificationPublisher notifications) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.workflowMapper = Objects.requireNonNull(workflowMapper, "workflowMapper");
        this.resultMapper = Objects.requireNonNull(objectMapper, "objectMapper").copy()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.attachmentService = attachmentService;
        this.notifications = Objects.requireNonNull(notifications, "notifications");
    }

    @Transactional
    public CreatedApplication updateProcurement(AuthenticatedUser actor, long applicationId,
                                                int expectedVersion, CreateProcurementRequest request) {
        LockedApplication locked = lockOwnedDraft(actor, applicationId, expectedVersion, ApplicationType.PROCUREMENT);
        PreparedProcurement prepared = prepareProcurement(request);
        requireOne(mapper.updateDraftHeader(applicationId, expectedVersion, request.title().trim(),
                trimToNull(request.remarks()), prepared.totalAmountMinor()), "draft header");
        requireOne(mapper.clearChosenQuote(applicationId), "procurement chosen quote reset");
        if (attachmentService != null) attachmentService.clearDraftBindings(actor, applicationId);
        mapper.deleteProcurementItems(applicationId);
        mapper.deleteProcurementQuotes(applicationId);
        requireOne(mapper.updateProcurementDetails(applicationId, request.reason().trim(),
                request.expectedDate(), request.budgetMinor(), request.singleSource(),
                request.singleSource() ? request.singleSourceReason().trim() : null), "procurement details");
        prepared.items().forEach(item -> requireOne(mapper.insertProcurementItem(applicationId, item),
                "procurement item"));
        Long chosenQuote = insertQuotes(applicationId, prepared.quotes());
        if (attachmentService != null) attachmentService.bindProcurement(actor, applicationId,
                prepared.attachmentIds(), prepared.quotes(), prepared.quoteAttachmentIds());
        requireOne(mapper.setChosenQuote(applicationId, chosenQuote), "chosen quote");
        return created(locked, expectedVersion + 1, prepared.totalAmountMinor());
    }

    @Transactional
    public CreatedApplication updateCustom(AuthenticatedUser actor, long applicationId,
                                           int expectedVersion, CreateCustomApplicationRequest request) {
        LockedApplication locked = lockOwnedDraft(actor, applicationId, expectedVersion, ApplicationType.CUSTOM);
        if (!Objects.equals(locked.templateVersionId(), request.templateVersionId())) {
            invalid("a custom draft cannot switch its template version");
        }
        validateCustomRequest(request, locked.departmentId());
        requireOne(mapper.updateDraftHeader(applicationId, expectedVersion, request.title().trim(),
                trimToNull(request.remarks()), request.totalAmountMinor()), "draft header");
        if (attachmentService != null) attachmentService.clearDraftBindings(actor, applicationId);
        mapper.deleteCustomFieldValues(applicationId);
        request.fields().forEach(field -> requireOne(mapper.insertCustomFieldValue(applicationId,
                request.templateVersionId(), field.fieldId(), trimToNull(field.value())), "custom field"));
        if (attachmentService != null) request.fields().forEach(field -> {
            int sequence = 0;
            for (Long attachmentId : field.attachmentIds() == null ? List.<Long>of() : field.attachmentIds()) {
                attachmentService.bindField(actor, applicationId, field.fieldId(), attachmentId, ++sequence);
            }
        });
        return created(locked, expectedVersion + 1, request.totalAmountMinor());
    }

    @Transactional
    public CreatedApplication updateTravel(AuthenticatedUser actor, long applicationId,
                                           int expectedVersion, CreateTravelRequest request) {
        LockedApplication locked = lockOwnedDraft(actor, applicationId, expectedVersion, ApplicationType.TRAVEL);
        var prepared = TravelRequestSupport.prepare(actor, request, mapper);
        requireOne(mapper.updateDraftHeader(applicationId, expectedVersion, prepared.title(),
                prepared.remarks(), prepared.budgetMinor()), "draft header");
        if (attachmentService != null) attachmentService.clearDraftBindings(actor, applicationId);
        mapper.deleteTravelCompanions(applicationId);
        requireOne(mapper.updateTravelDetails(applicationId, prepared.purpose(), prepared.origin(),
                prepared.destination(), prepared.startAt(), prepared.endAt(), prepared.budgetMinor(),
                prepared.durationDays(), prepared.transportMode(), prepared.transportModeNote()),
                "travel details");
        prepared.companions().forEach(companion -> requireOne(
                mapper.insertTravelCompanion(applicationId, companion), "travel companion"));
        if (attachmentService != null) {
            for (Long attachmentId : prepared.attachmentIds()) {
                attachmentService.bind(actor, applicationId,
                        new edu.zju.approval.attachment.AttachmentBindingRequest(attachmentId,
                                edu.zju.approval.attachment.AttachmentBindingRequest.AttachmentPurpose.APPLICATION,
                                null));
            }
        }
        return created(locked, expectedVersion + 1, prepared.budgetMinor());
    }

    @Transactional
    public CreatedApplication updateReimbursement(AuthenticatedUser actor, long applicationId,
            int expectedVersion, CreateReimbursementRequest request) {
        LockedApplication locked = lockOwnedDraft(actor, applicationId, expectedVersion,
                ApplicationType.REIMBURSEMENT);
        var prepared = ReimbursementRequestSupport.prepare(actor, request, mapper);
        requireOne(mapper.updateReimbursementDraftHeader(applicationId, expectedVersion, prepared.title(),
                prepared.remarks(), prepared.totalAmountMinor(), prepared.sourceApplicationId()), "draft header");
        mapper.deleteReimbursementReceipts(applicationId);
        mapper.deleteExpenseItems(applicationId);
        requireOne(mapper.updateReimbursementDetails(applicationId, prepared.sourceApplicationId(),
                prepared.explanation(), prepared.overBudgetReason()), "reimbursement details");
        for (var expense : prepared.expenses()) {
            requireOne(mapper.insertExpenseItem(applicationId, expense.row()), "expense item");
            requireId(expense.row().getId(), "expense item");
            if (attachmentService != null) for (var receipt : expense.receipts()) {
                attachmentService.bindReceipt(actor, applicationId,
                        new edu.zju.approval.attachment.ReceiptBindingRequest(receipt.attachmentId(),
                                expense.row().getId(), receipt.receiptNo()));
            }
        }
        return created(locked, expectedVersion + 1, prepared.totalAmountMinor());
    }

    @Transactional
    public void deleteDraft(AuthenticatedUser actor, long applicationId, int expectedVersion) {
        LockedApplication locked = lockOwnedDraft(actor, applicationId, expectedVersion, null);
        if (attachmentService != null) attachmentService.clearDraftBindings(actor, applicationId);
        switch (locked.applicationType()) {
            case PROCUREMENT -> {
                requireOne(mapper.clearChosenQuote(applicationId), "procurement chosen quote reset");
                mapper.deleteProcurementItems(applicationId);
                mapper.deleteProcurementQuotes(applicationId);
                requireOne(mapper.deleteProcurementDetails(applicationId), "procurement details deletion");
            }
            case TRAVEL -> {
                mapper.deleteTravelCompanions(applicationId);
                requireOne(mapper.deleteTravelDetails(applicationId), "travel details deletion");
            }
            case REIMBURSEMENT -> {
                mapper.deleteReimbursementReceipts(applicationId);
                mapper.deleteExpenseItems(applicationId);
                requireOne(mapper.deleteReimbursementDetails(applicationId), "reimbursement details deletion");
            }
            case CUSTOM -> mapper.deleteCustomFieldValues(applicationId);
        }
        requireOne(mapper.deleteDraft(applicationId, expectedVersion), "draft deletion");
    }

    @Transactional
    public CreatedApplication copyToDraft(AuthenticatedUser actor, long sourceApplicationId) {
        LockedApplication source = workflowMapper.lockApplication(sourceApplicationId)
                .orElseThrow(() -> failure(Reason.NOT_FOUND, "source application was not found"));
        requireOwner(actor, source);
        if (!COPYABLE.contains(source.status())) {
            throw failure(Reason.STATE_CONFLICT, "only a terminal application can be copied");
        }
        if (actor.departmentId() == null || actor.departmentId() <= 0) {
            throw failure(Reason.STATE_CONFLICT, "an active department membership is required");
        }
        ApplicationDetailHeader header = mapper.findDetailHeader(sourceApplicationId)
                .orElseThrow(() -> failure(Reason.PERSISTENCE_CONFLICT, "source application details are missing"));
        if (source.applicationType() == ApplicationType.CUSTOM) {
            mapper.findPublishedTemplate(source.templateVersionId(), actor.departmentId())
                    .orElseThrow(() -> failure(Reason.TEMPLATE_UNAVAILABLE,
                            "source template is unavailable for the applicant's current department"));
        }
        Long businessSourceId = source.applicationType() == ApplicationType.REIMBURSEMENT
                ? mapper.findReimbursementDetail(source.id())
                    .orElseThrow(() -> failure(Reason.PERSISTENCE_CONFLICT,
                            "source reimbursement details are missing"))
                    .sourceApplicationId()
                : null;
        var target = new ApplicationCreateRow(applicationNo(), source.applicationType(), actor.userId(),
                actor.departmentId(), header.title(), header.remarks(), header.totalAmountMinor(),
                source.templateVersionId(), businessSourceId, source.id());
        requireOne(mapper.insertApplication(target), "copied application");
        requireId(target.getId(), "copied application");
        java.util.Map<Long, Long> copiedQuoteIds = java.util.Map.of();
        switch (source.applicationType()) {
            case PROCUREMENT -> copiedQuoteIds = copyProcurement(source.id(), target.getId());
            case CUSTOM -> mapper.findCustomFields(source.id()).forEach(field -> requireOne(
                    mapper.insertCustomFieldValue(target.getId(), source.templateVersionId(),
                            field.fieldId(), field.valueText()), "copied custom field"));
            case TRAVEL -> {
                requireOne(mapper.copyTravelDetails(source.id(), target.getId()), "copied travel details");
                mapper.copyTravelCompanions(source.id(), target.getId());
            }
            case REIMBURSEMENT -> {
                requireOne(mapper.copyReimbursementDetails(source.id(), target.getId()),
                        "copied reimbursement details");
                int sourceExpenseCount = mapper.findExpenseItems(source.id()).size();
                int copiedExpenseCount = mapper.copyExpenseItems(source.id(), target.getId());
                if (sourceExpenseCount != copiedExpenseCount) {
                    throw failure(Reason.PERSISTENCE_CONFLICT,
                            "copied reimbursement expense count does not match the source");
                }
            }
        }
        if (attachmentService != null) attachmentService.copyApplicationAttachments(
                source.id(), target.getId(), actor.userId(), copiedQuoteIds);
        return new CreatedApplication(target.getId(), target.getApplicationNo(), source.applicationType(),
                ApplicationStatus.DRAFT, 0, header.totalAmountMinor());
    }

    @Transactional
    public WithdrawApplicationResult withdraw(AuthenticatedUser actor, long applicationId,
                                              WithdrawApplicationRequest request) {
        if (actor == null || request == null) invalid("actor and withdrawal request are required");
        LockedApplication application = workflowMapper.lockApplication(applicationId)
                .orElseThrow(() -> failure(Reason.NOT_FOUND, "application was not found"));
        requireOwner(actor, application);
        var instance = workflowMapper.lockWorkflowInstanceByApplicationId(application.id())
                .orElseThrow(() -> failure(Reason.STATE_CONFLICT, "application has no workflow instance"));
        List<LockedWorkflowNode> nodes = workflowMapper.lockNodesByInstanceId(instance.id()).stream()
                .sorted(Comparator.comparingInt(LockedWorkflowNode::sequenceNo).thenComparingLong(LockedWorkflowNode::id))
                .toList();
        List<edu.zju.approval.workflow.write.LockedWorkflowNode> lockedNodeSnapshot = nodes;
        var tasksByNode = new java.util.LinkedHashMap<Long, List<LockedWorkflowTask>>();
        for (LockedWorkflowNode node : nodes) {
            tasksByNode.put(node.id(), workflowMapper.lockTasksByNodeId(node.id()));
        }

        String hash = withdrawalHash(applicationId, request.expectedApplicationVersion());
        var existing = workflowMapper.lockIdempotencyRecord(actor.userId(), WITHDRAW_OPERATION,
                request.idempotencyKey());
        if (existing.isPresent()) return replayWithdrawal(existing.orElseThrow(), request, applicationId, hash);
        if (application.status() != ApplicationStatus.IN_APPROVAL
                || instance.status() != WorkflowInstanceStatus.PENDING) {
            throw failure(Reason.STATE_CONFLICT, "application workflow is not withdrawable");
        }
        if (application.rowVersion() != request.expectedApplicationVersion()) {
            throw failure(Reason.VERSION_CONFLICT, "application version changed before withdrawal");
        }
        if (nodes.stream().filter(node -> node.status() == WorkflowNodeStatus.PENDING).count() != 1
                || nodes.stream().anyMatch(node -> node.status() == WorkflowNodeStatus.WAITING
                && !tasksByNode.get(node.id()).isEmpty())) {
            throw failure(Reason.STATE_CONFLICT, "workflow contains inconsistent pending tasks");
        }

        Instant instant = clock.instant();
        LocalDateTime occurredAt = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        var idempotency = new CreateIdempotencyRecordCommand(actor.userId(), WITHDRAW_OPERATION,
                request.idempotencyKey(), applicationId, request.expectedApplicationVersion(), hash);
        int claimed = workflowMapper.insertIdempotencyRecord(idempotency);
        requireId(idempotency.getId(), "withdrawal idempotency record");
        if (claimed != 1) {
            return replayWithdrawal(workflowMapper.lockIdempotencyRecord(actor.userId(), WITHDRAW_OPERATION,
                    request.idempotencyKey()).orElseThrow(() -> failure(Reason.PERSISTENCE_CONFLICT,
                    "claimed withdrawal record is missing")), request, applicationId, hash);
        }

        Long currentNodeId = instance.currentNodeId();
        Long currentTaskId = null;
        for (LockedWorkflowNode node : lockedNodeSnapshot) {
            List<LockedWorkflowTask> tasks = tasksByNode.get(node.id());
            if (node.status() == WorkflowNodeStatus.PENDING) {
                if (!Objects.equals(currentNodeId, node.id()) || tasks.size() != 1
                        || tasks.getFirst().status() != WorkflowTaskStatus.PENDING) {
                    throw failure(Reason.STATE_CONFLICT, "current workflow task is inconsistent");
                }
                LockedWorkflowTask task = tasks.getFirst();
                requireOne(workflowMapper.cancelTask(task.id(), node.id(), occurredAt),
                        "pending task cancellation");
                requireOne(workflowMapper.updateNodeStatus(node.id(), instance.id(), WorkflowNodeStatus.PENDING,
                        WorkflowNodeStatus.CANCELLED, occurredAt), "current node cancellation");
                currentTaskId = task.id();
            } else if (node.status() == WorkflowNodeStatus.WAITING) {
                if (!tasks.isEmpty()) throw failure(Reason.STATE_CONFLICT, "waiting node already has a task");
                requireOne(workflowMapper.updateNodeStatus(node.id(), instance.id(), WorkflowNodeStatus.WAITING,
                        WorkflowNodeStatus.CANCELLED, occurredAt), "waiting node cancellation");
            }
        }
        if (currentNodeId == null || currentTaskId == null) {
            throw failure(Reason.STATE_CONFLICT, "workflow has no unique active node and task");
        }
        requireOne(workflowMapper.updateWorkflowInstance(instance.id(), WorkflowInstanceStatus.PENDING,
                instance.rowVersion(), WorkflowInstanceStatus.WITHDRAWN, null, occurredAt, occurredAt),
                "workflow withdrawal");
        requireOne(workflowMapper.updateApplicationStatus(application.id(), ApplicationStatus.IN_APPROVAL,
                application.rowVersion(), ApplicationStatus.WITHDRAWN, application.submittedAt(), occurredAt),
                "application withdrawal");
        var result = new WithdrawApplicationResult(application.id(), instance.id(),
                ApplicationStatus.WITHDRAWN, application.rowVersion() + 1, instant);
        requireOne(workflowMapper.insertApprovalLog(new CreateApprovalLogCommand(application.id(), instance.id(),
                currentNodeId, currentTaskId, idempotency.getId(), actor.userId(), ApprovalAction.WITHDRAW,
                null, null, null, ApplicationStatus.WITHDRAWN, request.idempotencyKey(), occurredAt)),
                "withdrawal approval log");
        notifications.applicationEvent(application.applicantId(), application.id(),
                NotificationType.APPLICATION_WITHDRAWN, request.idempotencyKey());
        requireOne(workflowMapper.completeIdempotencyRecord(idempotency.getId(), writeResult(result), occurredAt),
                "withdrawal idempotency completion");
        return result;
    }

    private LockedApplication lockOwnedDraft(AuthenticatedUser actor, long applicationId,
                                             int expectedVersion, ApplicationType expectedType) {
        if (expectedVersion < 0) invalid("draft version must be non-negative");
        LockedApplication locked = workflowMapper.lockApplication(applicationId)
                .orElseThrow(() -> failure(Reason.NOT_FOUND, "draft was not found"));
        requireOwner(actor, locked);
        if (locked.status() != ApplicationStatus.DRAFT) {
            throw failure(Reason.STATE_CONFLICT, "application is no longer a draft");
        }
        if (locked.rowVersion() != expectedVersion) {
            throw failure(Reason.VERSION_CONFLICT, "draft version changed");
        }
        if (expectedType != null && locked.applicationType() != expectedType) {
            invalid("draft type does not match the endpoint");
        }
        if (actor.departmentId() == null || actor.departmentId() != locked.departmentId()) {
            throw failure(Reason.STATE_CONFLICT, "draft department no longer matches the applicant");
        }
        return locked;
    }

    private java.util.Map<Long, Long> copyProcurement(long sourceId, long targetId) {
        ProcurementDetailRow detail = mapper.findProcurementDetail(sourceId)
                .orElseThrow(() -> failure(Reason.PERSISTENCE_CONFLICT, "source procurement details are missing"));
        requireOne(mapper.insertProcurementDetails(targetId, detail.reason(), detail.expectedDate(),
                detail.budgetMinor(), Boolean.TRUE.equals(detail.singleSource()), detail.singleSourceReason()),
                "copied procurement details");
        int sequence = 0;
        for (ProcurementView.Item item : mapper.findProcurementItems(sourceId)) {
            requireOne(mapper.insertProcurementItem(targetId, new ProcurementItemRow(item.itemName(),
                    item.specification(), new BigDecimal(item.quantity()), item.unit(), item.unitPriceMinor(),
                    item.lineTotalMinor(), ++sequence)), "copied procurement item");
        }
        List<ProcurementView.Quote> quotes = mapper.findProcurementQuotes(sourceId);
        var rows = quotes.stream().map(q -> new ProcurementQuoteRow(q.supplierName(), q.quoteTotalMinor(),
                q.quotedAt(), q.selected(), q.selectionReason(), q.purchaseUrl())).toList();
        Long selected = insertQuotes(targetId, rows);
        requireOne(mapper.setChosenQuote(targetId, selected), "copied chosen quote");
        var ids = new java.util.LinkedHashMap<Long, Long>();
        for (int index = 0; index < quotes.size(); index++) ids.put(quotes.get(index).id(), rows.get(index).getId());
        return ids;
    }

    private PreparedProcurement prepareProcurement(CreateProcurementRequest request) {
        if (request.quotes().stream().filter(CreateProcurementRequest.Quote::selected).count() > 1) {
            invalid("at most one quote may be selected while saving a draft");
        }
        long total = 0;
        List<ProcurementItemRow> items = new ArrayList<>();
        for (int index = 0; index < request.items().size(); index++) {
            var item = request.items().get(index);
            try {
                long line = item.quantity().multiply(BigDecimal.valueOf(item.unitPriceMinor()))
                        .setScale(0, RoundingMode.UNNECESSARY).longValueExact();
                total = Math.addExact(total, line);
                items.add(new ProcurementItemRow(item.itemName().trim(), trimToNull(item.specification()),
                        item.quantity(), item.unit().trim(), item.unitPriceMinor(), line, index + 1));
            } catch (ArithmeticException ex) {
                invalid("item totals must resolve to exact minor-unit values");
            }
        }
        List<ProcurementQuoteRow> quotes = request.quotes().stream().map(q -> new ProcurementQuoteRow(
                q.supplierName().trim(), q.quoteTotalMinor(), q.quotedAt(), q.selected(),
                trimToNull(q.selectionReason()), trimToNull(q.purchaseUrl()))).toList();
        var quoteAttachmentIds = request.quotes().stream()
                .map(quote -> quote.attachmentIds() == null ? List.<Long>of() : List.copyOf(quote.attachmentIds()))
                .toList();
        var applicationAttachmentIds = request.attachmentIds() == null
                ? List.<Long>of() : List.copyOf(request.attachmentIds());
        var allIds = new java.util.HashSet<Long>();
        for (Long id : applicationAttachmentIds) if (id == null || !allIds.add(id)) invalid("attachment IDs must be unique");
        for (List<Long> ids : quoteAttachmentIds) {
            for (Long id : ids) if (id == null || !allIds.add(id)) invalid("attachment IDs must be unique");
        }
        return new PreparedProcurement(total, items, quotes, applicationAttachmentIds, quoteAttachmentIds);
    }

    private void validateCustomRequest(CreateCustomApplicationRequest request, long departmentId) {
        mapper.findPublishedTemplate(request.templateVersionId(), departmentId)
                .orElseThrow(() -> failure(Reason.TEMPLATE_UNAVAILABLE,
                        "published template is unavailable for the draft department"));
        var allowed = mapper.findTemplateFieldsForCreate(request.templateVersionId()).stream()
                .collect(java.util.stream.Collectors.toMap(PublishedTemplateView.Field::id, field -> field));
        var seen = new java.util.HashSet<Long>();
        for (var value : request.fields()) {
            if (!seen.add(value.fieldId()) || !allowed.containsKey(value.fieldId())) {
                invalid("custom field does not belong to the selected template");
            }
            boolean attachmentField = "ATTACHMENT".equals(allowed.get(value.fieldId()).dataType());
            if (attachmentField && value.value() != null && !value.value().isBlank()) {
                invalid("attachment fields do not accept text values");
            }
            if (!attachmentField && value.attachmentIds() != null && !value.attachmentIds().isEmpty()) {
                invalid("non-attachment fields do not accept attachments");
            }
        }
    }

    private Long insertQuotes(long applicationId, List<ProcurementQuoteRow> quotes) {
        Long selected = null;
        for (ProcurementQuoteRow quote : quotes) {
            requireOne(mapper.insertProcurementQuote(applicationId, quote), "procurement quote");
            requireId(quote.getId(), "procurement quote");
            if (quote.isSelected()) selected = quote.getId();
        }
        return selected;
    }

    private WithdrawApplicationResult replayWithdrawal(LockedIdempotencyRecord record,
                                                       WithdrawApplicationRequest request,
                                                       long applicationId, String hash) {
        if (record.resourceId() != applicationId
                || !Objects.equals(record.draftVersion(), request.expectedApplicationVersion())
                || !record.requestHash().equals(hash)) {
            throw failure(Reason.IDEMPOTENCY_CONFLICT,
                    "idempotency key is already bound to another withdrawal");
        }
        if (record.status() != IdempotencyStatus.SUCCEEDED || record.savedResult() == null) {
            throw failure(Reason.IDEMPOTENCY_CONFLICT, "withdrawal idempotency record is incomplete");
        }
        try {
            WithdrawApplicationResult result = resultMapper.readValue(record.savedResult(),
                    WithdrawApplicationResult.class);
            if (result.applicationId() != applicationId) throw new IllegalArgumentException("wrong application");
            return result;
        } catch (Exception ex) {
            throw failure(Reason.IDEMPOTENCY_CONFLICT, "saved withdrawal result cannot be read");
        }
    }

    private String writeResult(WithdrawApplicationResult result) {
        try {
            return resultMapper.writeValueAsString(result);
        } catch (Exception ex) {
            throw failure(Reason.PERSISTENCE_CONFLICT, "withdrawal result cannot be serialized");
        }
    }

    private static String withdrawalHash(long applicationId, int version) {
        String canonical = WITHDRAW_OPERATION + "\n" + applicationId + "\n" + version;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private static CreatedApplication created(LockedApplication source, int rowVersion, Long totalAmountMinor) {
        return new CreatedApplication(source.id(), source.applicationNo(), source.applicationType(),
                ApplicationStatus.DRAFT, rowVersion, totalAmountMinor);
    }
    private static void requireOwner(AuthenticatedUser actor, LockedApplication application) {
        if (actor == null || actor.userId() != application.applicantId()) {
            throw failure(Reason.ACCESS_DENIED, "only the applicant may change this application");
        }
    }
    private static String applicationNo() {
        return "A" + UUID.randomUUID().toString().replace("-", "").substring(0, 30);
    }
    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String trimToNull(String value) {
        return blank(value) ? null : value.trim();
    }

    private static void invalid(String message) {
        throw failure(Reason.INVALID_REQUEST, message);
    }
    private static void requireOne(int affected, String operation) {
        if (affected != 1) throw failure(Reason.PERSISTENCE_CONFLICT,
                operation + " affected " + affected + " rows");
    }
    private static void requireId(Long id, String operation) {
        if (id == null || id <= 0) throw failure(Reason.PERSISTENCE_CONFLICT,
                operation + " did not return an id");
    }
    private static ApplicationPortalException failure(Reason reason, String message) {
        return new ApplicationPortalException(reason, message);
    }
    private record PreparedProcurement(long totalAmountMinor, List<ProcurementItemRow> items,
                                       List<ProcurementQuoteRow> quotes, List<Long> attachmentIds,
                                       List<List<Long>> quoteAttachmentIds) { }
}
