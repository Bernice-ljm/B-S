package edu.zju.approval.application.web;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.auth.AuthenticatedUser;
import edu.zju.approval.workflow.submission.SubmitApplicationCommand;
import edu.zju.approval.workflow.submission.SubmitApplicationResult;
import edu.zju.approval.workflow.submission.WorkflowSubmissionService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class ApplicationPortalService {
    private final ApplicationPortalMapper mapper;
    private final WorkflowSubmissionService submissionService;

    public ApplicationPortalService(ApplicationPortalMapper mapper,
                                    WorkflowSubmissionService submissionService) {
        this.mapper = mapper; this.submissionService = submissionService;
    }

    @Transactional
    public CreatedApplication createProcurement(AuthenticatedUser actor, CreateProcurementRequest request) {
        long departmentId = requireDepartment(actor);
        if (request.singleSource() && blank(request.singleSourceReason())) {
            invalid("single-source procurement requires a reason");
        }
        if (!request.singleSource() && request.quotes().size() < 2) {
            invalid("non-single-source procurement requires at least two quotes");
        }
        long selectedCount = request.quotes().stream().filter(CreateProcurementRequest.Quote::selected).count();
        if (selectedCount != 1) invalid("exactly one quote must be selected");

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
        var selected = request.quotes().stream().filter(CreateProcurementRequest.Quote::selected)
                .findFirst().orElseThrow();
        long minimum = request.quotes().stream().mapToLong(CreateProcurementRequest.Quote::quoteTotalMinor)
                .min().orElseThrow();
        if (selected.quoteTotalMinor() > minimum && blank(selected.selectionReason())) {
            invalid("selecting a non-lowest quote requires a reason");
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
        }
        requireOne(mapper.setChosenQuote(application.getId(), chosenQuote), "chosen quote");
        return new CreatedApplication(application.getId(), application.getApplicationNo(),
                ApplicationType.PROCUREMENT, ApplicationStatus.DRAFT, 0);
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
            if ("ATTACHMENT".equals(allowed.get(value.fieldId()).dataType())) {
                invalid("attachment template fields require the attachment stage");
            }
        }
        var application = new ApplicationCreateRow(applicationNo(), ApplicationType.CUSTOM,
                actor.userId(), departmentId, request.title().trim(), trimToNull(request.remarks()),
                request.totalAmountMinor(), request.templateVersionId());
        requireOne(mapper.insertApplication(application), "application");
        requireId(application.getId(), "application");
        request.fields().forEach(field -> requireOne(mapper.insertCustomFieldValue(application.getId(),
                request.templateVersionId(), field.fieldId(), trimToNull(field.value())), "custom field"));
        return new CreatedApplication(application.getId(), application.getApplicationNo(),
                ApplicationType.CUSTOM, ApplicationStatus.DRAFT, 0);
    }

    public SubmitApplicationResult submit(AuthenticatedUser actor, long applicationId,
                                          SubmitApplicationRequest request) {
        return submissionService.submit(actor.userId(), new SubmitApplicationCommand(applicationId,
                request.expectedDraftVersion(), request.idempotencyKey()));
    }

    @Transactional(readOnly = true)
    public ApplicationPage mine(AuthenticatedUser actor, int page, int size) {
        if (page < 0 || size < 1 || size > 100) invalid("application page is invalid");
        long offset = Math.multiplyExact((long) page, size);
        return new ApplicationPage(mapper.findMine(actor.userId(), size, offset),
                mapper.countMine(actor.userId()), page, size);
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
        if (header.applicationType() == ApplicationType.PROCUREMENT) {
            var detail = mapper.findProcurementDetail(applicationId).orElseThrow(() ->
                    new ApplicationPortalException(ApplicationPortalException.Reason.PERSISTENCE_CONFLICT,
                            "procurement details are missing"));
            procurement = new ProcurementView(detail.reason(), detail.expectedDate(), detail.budgetMinor(),
                    detail.singleSource(), detail.singleSourceReason(), mapper.findProcurementItems(applicationId),
                    mapper.findProcurementQuotes(applicationId));
        }
        var fields = new LinkedHashMap<String, String>();
        mapper.findCustomFields(applicationId).forEach(field -> fields.put(field.label(), field.valueText()));
        return new ApplicationDetails(header.id(), header.applicationNo(), header.applicationType(),
                header.title(), header.remarks(), header.totalAmountMinor(), header.status(), header.rowVersion(),
                header.applicantName(), header.departmentName(), header.submittedAt(), header.createdAt(),
                header.workflowStatus(), procurement, fields, mapper.findProgress(applicationId),
                mapper.findHistory(applicationId));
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
    private static String applicationNo() { return "A" + UUID.randomUUID().toString().replace("-", "").substring(0, 30); }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static String trimToNull(String value) { return blank(value) ? null : value.trim(); }
    private static void invalid(String message) { throw new ApplicationPortalException(ApplicationPortalException.Reason.INVALID_REQUEST, message); }
    private static void requireOne(int affected, String object) {
        if (affected != 1) throw new ApplicationPortalException(ApplicationPortalException.Reason.PERSISTENCE_CONFLICT,
                object + " write affected " + affected + " rows");
    }
    private static void requireId(Long id, String object) {
        if (id == null || id <= 0) throw new ApplicationPortalException(ApplicationPortalException.Reason.PERSISTENCE_CONFLICT,
                object + " did not return an id");
    }
}
