package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.application.draft.ExpenseItem;
import edu.zju.approval.application.draft.ReimbursementBudgetPolicy;
import edu.zju.approval.application.draft.ReimbursementReceipt;
import edu.zju.approval.application.warning.DuplicateReceiptCheckView;
import edu.zju.approval.application.warning.DuplicateReceiptWarningService;
import edu.zju.approval.attachment.AttachmentBindingRequest;
import edu.zju.approval.attachment.AttachmentService;
import edu.zju.approval.auth.AuthenticatedUser;
import edu.zju.approval.workflow.submission.SubmitApplicationCommand;
import edu.zju.approval.workflow.submission.SubmitApplicationResult;
import edu.zju.approval.workflow.submission.WorkflowSubmissionService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class ApplicationPortalService {
    private final ApplicationPortalMapper mapper;
    private final WorkflowSubmissionService submissionService;
    private final AttachmentService attachmentService;
    private final DuplicateReceiptWarningService duplicateReceiptWarnings;

    @Autowired
    public ApplicationPortalService(ApplicationPortalMapper mapper,
                                    WorkflowSubmissionService submissionService,
                                    AttachmentService attachmentService,
                                    DuplicateReceiptWarningService duplicateReceiptWarnings) {
        this.mapper = mapper; this.submissionService = submissionService;
        this.attachmentService = attachmentService;
        this.duplicateReceiptWarnings = duplicateReceiptWarnings;
    }

    public ApplicationPortalService(ApplicationPortalMapper mapper,
                                    WorkflowSubmissionService submissionService,
                                    AttachmentService attachmentService) {
        this(mapper, submissionService, attachmentService, null);
    }

    @Transactional
    public CreatedApplication createProcurement(AuthenticatedUser actor, CreateProcurementRequest request) {
        long departmentId = requireDepartment(actor);
        long selectedCount = request.quotes().stream().filter(CreateProcurementRequest.Quote::selected).count();
        if (selectedCount > 1) invalid("at most one quote may be selected while saving a draft");

        long total = 0;
        var itemRows = new java.util.ArrayList<ProcurementItemRow>();
        for (int index = 0; index < request.items().size(); index++) {
            var item = request.items().get(index);
            long line;
            try {
                line = item.quantity().multiply(java.math.BigDecimal.valueOf(item.unitPriceMinor()))
                        .setScale(0, RoundingMode.UNNECESSARY).longValueExact();
                total = Math.addExact(total, line);
            } catch (ArithmeticException ex) {
                invalid("item totals must resolve to exact minor-unit values"); return null;
            }
            itemRows.add(new ProcurementItemRow(item.itemName().trim(), trimToNull(item.specification()),
                    item.quantity(), item.unit().trim(), item.unitPriceMinor(), line, index + 1));
        }
        var application = new ApplicationCreateRow(applicationNo(), ApplicationType.PROCUREMENT,
                actor.userId(), departmentId, request.title().trim(), trimToNull(request.remarks()), total, null);
        requireOne(mapper.insertApplication(application), "application");
        requireId(application.getId(), "application");
        requireOne(mapper.insertProcurementDetails(application.getId(), request.reason().trim(),
                request.expectedDate(), request.budgetMinor(), request.singleSource(),
                request.singleSource() ? request.singleSourceReason().trim() : null), "procurement details");
        itemRows.forEach(item -> requireOne(mapper.insertProcurementItem(application.getId(), item),
                "procurement item"));

        Long chosenQuote = null;
        for (var quote : request.quotes()) {
            var row = new ProcurementQuoteRow(quote.supplierName().trim(), quote.quoteTotalMinor(), quote.quotedAt(),
                    quote.selected(), trimToNull(quote.selectionReason()), trimToNull(quote.purchaseUrl()));
            requireOne(mapper.insertProcurementQuote(application.getId(), row), "procurement quote");
            requireId(row.getId(), "procurement quote");
            if (quote.selected()) chosenQuote = row.getId();
            if (quote.attachmentIds() != null) {
                for (Long attachmentId : quote.attachmentIds()) {
                    attachmentService.bind(actor, application.getId(), new AttachmentBindingRequest(
                            attachmentId, AttachmentBindingRequest.AttachmentPurpose.QUOTE, row.getId()));
                }
            }
        }
        for (Long attachmentId : request.attachmentIds() == null ? List.<Long>of() : request.attachmentIds()) {
            attachmentService.bind(actor, application.getId(), new AttachmentBindingRequest(attachmentId,
                    AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null));
        }
        requireOne(mapper.setChosenQuote(application.getId(), chosenQuote), "chosen quote");
        return new CreatedApplication(application.getId(), application.getApplicationNo(),
                ApplicationType.PROCUREMENT, ApplicationStatus.DRAFT, 0, total);
    }

    @Transactional
    public CreatedApplication createCustom(AuthenticatedUser actor, CreateCustomApplicationRequest request) {
        long departmentId = requireDepartment(actor);
        mapper.findPublishedTemplate(request.templateVersionId(), departmentId)
                .orElseThrow(() -> new ApplicationPortalException(
                        ApplicationPortalException.Reason.TEMPLATE_UNAVAILABLE,
                        "published template is unavailable for the applicant department"));
        var definitions = mapper.findTemplateFieldsForCreate(request.templateVersionId());
        var allowed = definitions.stream().collect(java.util.stream.Collectors.toMap(
                PublishedTemplateView.Field::id, field -> field));
        Set<Long> seen = new HashSet<>();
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
        var application = new ApplicationCreateRow(applicationNo(), ApplicationType.CUSTOM,
                actor.userId(), departmentId, request.title().trim(), trimToNull(request.remarks()),
                request.totalAmountMinor(), request.templateVersionId());
        requireOne(mapper.insertApplication(application), "application");
        requireId(application.getId(), "application");
        request.fields().forEach(field -> requireOne(mapper.insertCustomFieldValue(application.getId(),
                request.templateVersionId(), field.fieldId(), trimToNull(field.value())), "custom field"));
        request.fields().forEach(field -> {
            int sequence = 0;
            for (Long attachmentId : field.attachmentIds() == null ? List.<Long>of() : field.attachmentIds()) {
                attachmentService.bindField(actor, application.getId(), field.fieldId(), attachmentId, ++sequence);
            }
        });
        return new CreatedApplication(application.getId(), application.getApplicationNo(),
                ApplicationType.CUSTOM, ApplicationStatus.DRAFT, 0, request.totalAmountMinor());
    }

    @Transactional
    public CreatedApplication createTravel(AuthenticatedUser actor, CreateTravelRequest request) {
        long departmentId = requireDepartment(actor);
        var prepared = TravelRequestSupport.prepare(actor, request, mapper);
        var application = new ApplicationCreateRow(applicationNo(), ApplicationType.TRAVEL,
                actor.userId(), departmentId, prepared.title(), prepared.remarks(),
                prepared.budgetMinor(), null);
        requireOne(mapper.insertApplication(application), "application");
        requireId(application.getId(), "application");
        requireOne(mapper.insertTravelDetails(application.getId(), prepared.purpose(), prepared.origin(),
                prepared.destination(), prepared.startAt(), prepared.endAt(), prepared.budgetMinor(),
                prepared.durationDays(), prepared.transportMode(), prepared.transportModeNote()),
                "travel details");
        prepared.companions().forEach(companion -> requireOne(
                mapper.insertTravelCompanion(application.getId(), companion), "travel companion"));
        for (Long attachmentId : prepared.attachmentIds()) {
            attachmentService.bind(actor, application.getId(), new AttachmentBindingRequest(
                    attachmentId, AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null));
        }
        return new CreatedApplication(application.getId(), application.getApplicationNo(),
                ApplicationType.TRAVEL, ApplicationStatus.DRAFT, 0, prepared.budgetMinor());
    }

    @Transactional
    public CreatedApplication createReimbursement(AuthenticatedUser actor, CreateReimbursementRequest request) {
        long departmentId = requireDepartment(actor);
        var prepared = ReimbursementRequestSupport.prepare(actor, request, mapper);
        var application = new ApplicationCreateRow(applicationNo(), ApplicationType.REIMBURSEMENT,
                actor.userId(), departmentId, prepared.title(), prepared.remarks(),
                prepared.totalAmountMinor(), null, prepared.sourceApplicationId());
        requireOne(mapper.insertApplication(application), "application");
        requireId(application.getId(), "application");
        requireOne(mapper.insertReimbursementDetails(application.getId(), prepared.sourceApplicationId(),
                prepared.explanation(), prepared.budgetPolicy(), prepared.overBudgetReason()),
                "reimbursement details");
        insertReimbursementExpenses(actor, application.getId(), prepared.expenses());
        return new CreatedApplication(application.getId(), application.getApplicationNo(),
                ApplicationType.REIMBURSEMENT, ApplicationStatus.DRAFT, 0, prepared.totalAmountMinor());
    }

    public SubmitApplicationResult submit(AuthenticatedUser actor, long applicationId,
                                          SubmitApplicationRequest request) {
        return submissionService.submit(actor.userId(), new SubmitApplicationCommand(applicationId,
                request.expectedDraftVersion(), request.idempotencyKey()));
    }

    @Transactional(readOnly = true)
    public ApplicationPage mine(AuthenticatedUser actor, int page, int size, String statusValue) {
        return mine(actor, page, size, statusValue, null, null, null, null);
    }

    @Transactional(readOnly = true)
    public ApplicationPage mine(AuthenticatedUser actor, int page, int size, String statusValue,
                                String typeValue, String keywordValue,
                                LocalDate submittedFrom, LocalDate submittedTo) {
        if (page < 0 || size < 1 || size > 100) invalid("application page is invalid");
        ApplicationStatus status = parseStatus(statusValue, false);
        ApplicationType type = parseType(typeValue);
        String keyword = queryKeyword(keywordValue);
        DateRange submittedRange = dateRange(submittedFrom, submittedTo, "submission");
        long offset = Math.multiplyExact((long) page, size);
        return new ApplicationPage(mapper.findMine(actor.userId(), status, type, keyword,
                        submittedRange.from(), submittedRange.toExclusive(), size, offset),
                mapper.countMine(actor.userId(), status, type, keyword,
                        submittedRange.from(), submittedRange.toExclusive()), page, size);
    }

    @Transactional(readOnly = true)
    public ApplicationPage completed(AuthenticatedUser actor, int page, int size, String statusValue,
                                     String typeValue, String keywordValue) {
        if (page < 0 || size < 1 || size > 100) invalid("completed application page is invalid");
        ApplicationStatus status = parseStatus(statusValue, true);
        ApplicationType type = parseType(typeValue);
        String keyword = queryKeyword(keywordValue);
        long offset = Math.multiplyExact((long) page, size);
        return new ApplicationPage(mapper.findCompleted(actor.userId(), status, type, keyword, size, offset),
                mapper.countCompleted(actor.userId(), status, type, keyword), page, size);
    }

    @Transactional(readOnly = true)
    public ApplicationDetails details(AuthenticatedUser actor, long applicationId) {
        var header = mapper.findDetailHeader(applicationId).orElseThrow(() ->
                new ApplicationPortalException(ApplicationPortalException.Reason.NOT_FOUND,
                        "application was not found"));
        if (!mapper.isParticipant(applicationId, actor.userId())) {
            throw new ApplicationPortalException(ApplicationPortalException.Reason.ACCESS_DENIED,
                    "application is not visible to the current user");
        }
        ProcurementView procurement = null;
        TravelView travel = null;
        ReimbursementView reimbursement = null;
        if (header.applicationType() == ApplicationType.PROCUREMENT) {
            var detail = mapper.findProcurementDetail(applicationId).orElseThrow(() ->
                    new ApplicationPortalException(ApplicationPortalException.Reason.PERSISTENCE_CONFLICT,
                            "procurement details are missing"));
            procurement = new ProcurementView(detail.reason(), detail.expectedDate(), detail.budgetMinor(),
                    detail.singleSource(), detail.singleSourceReason(), mapper.findProcurementItems(applicationId),
                    mapper.findProcurementQuotes(applicationId));
        }
        if (header.applicationType() == ApplicationType.TRAVEL) {
            var detail = mapper.findTravelDetail(applicationId).orElseThrow(() ->
                    new ApplicationPortalException(ApplicationPortalException.Reason.PERSISTENCE_CONFLICT,
                            "travel details are missing"));
            travel = new TravelView(detail.purpose(), detail.origin(), detail.destination(),
                    detail.startAt(), detail.endAt(), detail.budgetMinor(), detail.durationDays(),
                    detail.transportMode(), detail.transportModeNote(),
                    mapper.findTravelCompanions(applicationId));
        }
        Long copiedFromApplicationId = header.copiedFromApplicationId();
        if (header.applicationType() == ApplicationType.REIMBURSEMENT) {
            var detail = mapper.findReimbursementDetail(applicationId).orElseThrow(() ->
                    new ApplicationPortalException(ApplicationPortalException.Reason.PERSISTENCE_CONFLICT,
                            "reimbursement details are missing"));
            List<ReimbursementReceipt> receiptRecords = mapper.findReimbursementReceipts(applicationId);
            var receiptsByExpense = new java.util.HashMap<Long, List<ReimbursementReceipt>>();
            receiptRecords.forEach(receipt ->
                    receiptsByExpense.computeIfAbsent(receipt.expenseItemId(), ignored -> new java.util.ArrayList<>())
                            .add(receipt));
            var expenses = mapper.findExpenseItems(applicationId).stream().map(item ->
                    new ReimbursementView.Expense(item.id(), item.sequenceNo(), item.expenseType(),
                            item.incurredAt(), item.amountMinor(), item.purpose(), item.noReceiptException(),
                            item.exceptionReason(), receiptsByExpense.getOrDefault(item.id(), List.of()).stream()
                            .map(receipt -> new ReimbursementView.Receipt(receipt.attachmentId(), receipt.receiptNo(),
                                    receipt.originalName(), receipt.mimeType(), receipt.sizeBytes(),
                                    receipt.uploaderName())).toList()))
                    .toList();
            ReimbursementSourceOption source = detail.sourceApplicationId() == null ? null
                    : mapper.findEligibleReimbursementSource(header.applicantId(), detail.sourceApplicationId())
                    .orElse(null);
            DuplicateReceiptCheckView duplicateReceiptCheck = duplicateReceiptWarnings == null
                    ? DuplicateReceiptCheckView.available(List.of())
                    : duplicateReceiptWarnings.check(applicationId, receiptRecords);
            reimbursement = new ReimbursementView(detail.explanation(), detail.sourceApplicationId(),
                    detail.budgetPolicySnapshot(), detail.overBudgetReason(), source, expenses,
                    duplicateReceiptCheck);
        }
        var fields = new LinkedHashMap<String, String>();
        mapper.findCustomFields(applicationId).forEach(field -> fields.put(field.label(), field.valueText()));
        return new ApplicationDetails(header.id(), header.applicantId(), header.applicationNo(), header.applicationType(),
                header.title(), header.remarks(), header.totalAmountMinor(),
                header.templateVersionId(), copiedFromApplicationId,
                header.status(), header.rowVersion(),
                header.applicantName(), header.departmentName(), header.submittedAt(), header.createdAt(),
                header.workflowStatus(), procurement, travel, reimbursement, fields, mapper.findProgress(applicationId),
                mapper.findHistory(applicationId), attachmentService.listForApplication(applicationId));
    }

    @Transactional(readOnly = true)
    public List<ReimbursementSourceOption> reimbursementSources(AuthenticatedUser actor) {
        requireDepartment(actor);
        return mapper.findEligibleReimbursementSources(actor.userId());
    }

    private void insertReimbursementExpenses(AuthenticatedUser actor, long applicationId,
            List<ReimbursementRequestSupport.PreparedExpense> expenses) {
        for (var expense : expenses) {
            requireOne(mapper.insertExpenseItem(applicationId, expense.row()), "expense item");
            requireId(expense.row().getId(), "expense item");
            for (var receipt : expense.receipts()) {
                attachmentService.bindReceipt(actor, applicationId,
                        new edu.zju.approval.attachment.ReceiptBindingRequest(receipt.attachmentId(),
                                expense.row().getId(), receipt.receiptNo()));
            }
        }
    }

    @Transactional(readOnly = true)
    public List<TravelCompanionOption> travelCompanionOptions(AuthenticatedUser actor, String keywordValue) {
        requireDepartment(actor);
        String keyword = trimToNull(keywordValue);
        if (keyword != null && keyword.length() > 100) invalid("companion keyword is too long");
        return mapper.findTravelCompanionOptions(actor.userId(), keyword, 20);
    }

    @Transactional(readOnly = true)
    public List<PublishedTemplateView> templates(AuthenticatedUser actor) {
        long departmentId = requireDepartment(actor);
        return mapper.findPublishedTemplates(departmentId).stream()
                .map(row -> new PublishedTemplateView(row.templateVersionId(), row.templateName(), row.versionNo(),
                        mapper.findPublishedTemplateFields(row.templateVersionId())))
                .toList();
    }

    private static long requireDepartment(AuthenticatedUser actor) {
        if (actor == null || actor.departmentId() == null || actor.departmentId() <= 0) {
            throw new ApplicationPortalException(ApplicationPortalException.Reason.INVALID_REQUEST,
                    "an active department membership is required");
        }
        return actor.departmentId();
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
        throw new ApplicationPortalException(ApplicationPortalException.Reason.INVALID_REQUEST, message);
    }
    private static ApplicationStatus parseStatus(String value, boolean terminalOnly) {
        if (blank(value)) return null;
        try {
            ApplicationStatus status = ApplicationStatus.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
            if (terminalOnly && status != ApplicationStatus.APPROVED
                    && status != ApplicationStatus.REJECTED && status != ApplicationStatus.WITHDRAWN) {
                invalid("completed status must be APPROVED, REJECTED, or WITHDRAWN");
            }
            return status;
        } catch (IllegalArgumentException ex) {
            invalid("application status is invalid");
            return null;
        }
    }
    private static ApplicationType parseType(String value) {
        if (blank(value)) return null;
        try {
            return ApplicationType.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            invalid("application type is invalid");
            return null;
        }
    }
    private static String queryKeyword(String value) {
        String keyword = trimToNull(value);
        if (keyword != null && keyword.length() > 200) invalid("application keyword is too long");
        return keyword;
    }
    private static DateRange dateRange(LocalDate from, LocalDate to, String label) {
        if ((from == null) != (to == null)) invalid(label + " date range requires both boundaries");
        if (from == null) return new DateRange(null, null);
        if (from.isAfter(to)) invalid(label + " date range is reversed");
        return new DateRange(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }
    private record DateRange(LocalDateTime from, LocalDateTime toExclusive) { }
    private static void requireOne(int affected, String object) {
        if (affected != 1) throw new ApplicationPortalException(ApplicationPortalException.Reason.PERSISTENCE_CONFLICT,
                object + " write affected " + affected + " rows");
    }
    private static void requireId(Long id, String object) {
        if (id == null || id <= 0) throw new ApplicationPortalException(ApplicationPortalException.Reason.PERSISTENCE_CONFLICT,
                object + " did not return an id");
    }
}
