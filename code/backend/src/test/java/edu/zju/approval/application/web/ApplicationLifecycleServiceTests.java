package edu.zju.approval.application.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.auth.AuthenticatedUser;
import edu.zju.approval.attachment.AttachmentService;
import edu.zju.approval.notification.NotificationPublisher;
import edu.zju.approval.notification.NotificationType;
import edu.zju.approval.workflow.runtime.ApprovalMode;
import edu.zju.approval.workflow.runtime.WorkflowInstanceStatus;
import edu.zju.approval.workflow.runtime.WorkflowNodeStatus;
import edu.zju.approval.workflow.runtime.WorkflowTaskStatus;
import edu.zju.approval.workflow.write.CreateIdempotencyRecordCommand;
import edu.zju.approval.workflow.write.LockedApplication;
import edu.zju.approval.workflow.write.LockedWorkflowInstance;
import edu.zju.approval.workflow.write.LockedWorkflowNode;
import edu.zju.approval.workflow.write.LockedWorkflowTask;
import edu.zju.approval.workflow.write.SnapshotPersistenceState;
import edu.zju.approval.workflow.write.WorkflowWriteMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApplicationLifecycleServiceTests {
    private static final Instant NOW = Instant.parse("2026-12-13T04:00:00Z");
    private final ApplicationPortalMapper portal = mock(ApplicationPortalMapper.class);
    private final WorkflowWriteMapper workflow = mock(WorkflowWriteMapper.class);
    private final AttachmentService attachments = mock(AttachmentService.class);
    private final NotificationPublisher notifications = mock(NotificationPublisher.class);
    private final AuthenticatedUser applicant = new AuthenticatedUser(
            7, "applicant", "Applicant", 3L, Set.of("EMPLOYEE"), "ACTIVE");
    private ApplicationLifecycleService service;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        service = new ApplicationLifecycleService(portal, workflow, objectMapper,
                Clock.fixed(NOW, ZoneOffset.UTC), attachments, notifications);
    }

    @Test
    void anotherUsersDraftCannotBeDeleted() {
        when(workflow.lockApplication(41)).thenReturn(Optional.of(application(
                41, 99, ApplicationType.PROCUREMENT, ApplicationStatus.DRAFT, 0)));

        assertThatThrownBy(() -> service.deleteDraft(applicant, 41, 0))
                .isInstanceOf(ApplicationPortalException.class)
                .extracting(error -> ((ApplicationPortalException) error).reason())
                .isEqualTo(ApplicationPortalException.Reason.ACCESS_DENIED);

        verify(portal, never()).deleteDraft(anyLong(), anyInt());
    }

    @Test
    void submittedApplicationCannotBeEditedThroughDraftEndpoint() {
        when(workflow.lockApplication(42)).thenReturn(Optional.of(application(
                42, 7, ApplicationType.PROCUREMENT, ApplicationStatus.IN_APPROVAL, 1)));

        assertThatThrownBy(() -> service.updateProcurement(applicant, 42, 1, procurementRequest()))
                .isInstanceOf(ApplicationPortalException.class)
                .extracting(error -> ((ApplicationPortalException) error).reason())
                .isEqualTo(ApplicationPortalException.Reason.STATE_CONFLICT);

        verify(portal, never()).updateDraftHeader(anyLong(), anyInt(), any(), any(), any());
    }

    @Test
    void oneItemDraftCanBeSavedAndReturnsServerRecalculatedTotal() throws Exception {
        when(workflow.lockApplication(43)).thenReturn(Optional.of(application(
                43, 7, ApplicationType.PROCUREMENT, ApplicationStatus.DRAFT, 2)));
        when(portal.updateDraftHeader(43, 2, "title", null, 100L)).thenReturn(1);
        when(portal.clearChosenQuote(43)).thenReturn(1);
        when(portal.updateProcurementDetails(eq(43L), eq("reason"), any(), eq(1000L),
                eq(false), eq(null))).thenReturn(1);
        when(portal.insertProcurementItem(eq(43L), any())).thenReturn(1);
        when(portal.insertProcurementQuote(eq(43L), any())).thenAnswer(invocation -> {
            ProcurementQuoteRow row = invocation.getArgument(1);
            var id = ProcurementQuoteRow.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(row, row.isSelected() ? 501L : 502L);
            return 1;
        });
        when(portal.setChosenQuote(43, 501L)).thenReturn(1);

        CreatedApplication result = service.updateProcurement(applicant, 43, 2, procurementRequest());

        assertThat(result.rowVersion()).isEqualTo(3);
        assertThat(result.totalAmountMinor()).isEqualTo(100L);
        verify(portal).updateDraftHeader(43, 2, "title", null, 100L);
    }

    @Test
    void deletingProcurementDraftClearsQuoteAttachmentsBeforeQuoteRows() {
        when(workflow.lockApplication(44)).thenReturn(Optional.of(application(
                44, 7, ApplicationType.PROCUREMENT, ApplicationStatus.DRAFT, 1)));
        when(portal.clearChosenQuote(44)).thenReturn(1);
        when(portal.deleteProcurementDetails(44)).thenReturn(1);
        when(portal.deleteDraft(44, 1)).thenReturn(1);

        service.deleteDraft(applicant, 44, 1);

        var order = inOrder(attachments, portal);
        order.verify(attachments).clearDraftBindings(applicant, 44);
        order.verify(portal).clearChosenQuote(44);
        order.verify(portal).deleteProcurementQuotes(44);
        order.verify(portal).deleteProcurementDetails(44);
        order.verify(portal).deleteDraft(44, 1);
    }

    @Test
    void updatesOwnedTravelDraftAndReplacesCompanionsAndAttachments() {
        when(workflow.lockApplication(45)).thenReturn(Optional.of(application(
                45, 7, ApplicationType.TRAVEL, ApplicationStatus.DRAFT, 2)));
        when(portal.updateDraftHeader(45, 2, "Trip", "notes", 12345L)).thenReturn(1);
        when(portal.updateTravelDetails(eq(45L), eq("Customer visit"), eq("Hangzhou"),
                eq("Shanghai"), any(), any(), eq(12345L), eq(2),
                eq(edu.zju.approval.application.draft.TransportMode.RAIL), eq(null))).thenReturn(1);
        when(portal.insertTravelCompanion(eq(45L), any())).thenReturn(1);

        CreatedApplication result = service.updateTravel(applicant, 45, 2, travelRequest());

        assertThat(result.rowVersion()).isEqualTo(3);
        assertThat(result.totalAmountMinor()).isEqualTo(12345L);
        var order = inOrder(portal, attachments);
        order.verify(portal).updateDraftHeader(45, 2, "Trip", "notes", 12345L);
        order.verify(attachments).clearDraftBindings(applicant, 45);
        order.verify(portal).deleteTravelCompanions(45);
        order.verify(portal).updateTravelDetails(eq(45L), eq("Customer visit"), eq("Hangzhou"),
                eq("Shanghai"), any(), any(), eq(12345L), eq(2),
                eq(edu.zju.approval.application.draft.TransportMode.RAIL), eq(null));
        order.verify(portal).insertTravelCompanion(eq(45L), any());
        order.verify(attachments).bind(eq(applicant), eq(45L), any());
    }

    @Test
    void deletingTravelDraftClearsAttachmentsAndChildrenBeforeApplication() {
        when(workflow.lockApplication(46)).thenReturn(Optional.of(application(
                46, 7, ApplicationType.TRAVEL, ApplicationStatus.DRAFT, 1)));
        when(portal.deleteTravelDetails(46)).thenReturn(1);
        when(portal.deleteDraft(46, 1)).thenReturn(1);

        service.deleteDraft(applicant, 46, 1);

        var order = inOrder(attachments, portal);
        order.verify(attachments).clearDraftBindings(applicant, 46);
        order.verify(portal).deleteTravelCompanions(46);
        order.verify(portal).deleteTravelDetails(46);
        order.verify(portal).deleteDraft(46, 1);
    }

    @Test
    void withdrawalCancelsActiveTaskAndUnfinishedNodesAtomically() {
        var application = application(50, 7, ApplicationType.PROCUREMENT, ApplicationStatus.IN_APPROVAL, 1);
        var instance = new LockedWorkflowInstance(60, 50, null, "PROCUREMENT_V1", "{}", "hash",
                SnapshotPersistenceState.READY, 71L, WorkflowInstanceStatus.PENDING, 2, null);
        var current = node(71, 60, 1, WorkflowNodeStatus.PENDING);
        var waiting = node(72, 60, 2, WorkflowNodeStatus.WAITING);
        var task = new LockedWorkflowTask(81, 71, 91, 8, 8, WorkflowTaskStatus.PENDING,
                null, null, null, LocalDateTime.now(), LocalDateTime.now());
        when(workflow.lockApplication(50)).thenReturn(Optional.of(application));
        when(workflow.lockWorkflowInstanceByApplicationId(50)).thenReturn(Optional.of(instance));
        when(workflow.lockNodesByInstanceId(60)).thenReturn(List.of(current, waiting));
        when(workflow.lockTasksByNodeId(71)).thenReturn(List.of(task));
        when(workflow.lockTasksByNodeId(72)).thenReturn(List.of());
        when(workflow.lockIdempotencyRecord(7, ApplicationLifecycleService.WITHDRAW_OPERATION, "withdraw-1"))
                .thenReturn(Optional.empty());
        when(workflow.insertIdempotencyRecord(any())).thenAnswer(invocation -> {
            ((CreateIdempotencyRecordCommand) invocation.getArgument(0)).setId(101L);
            return 1;
        });
        when(workflow.cancelTask(eq(81L), eq(71L), any())).thenReturn(1);
        when(workflow.updateNodeStatus(anyLong(), eq(60L), any(), eq(WorkflowNodeStatus.CANCELLED), any()))
                .thenReturn(1);
        when(workflow.updateWorkflowInstance(eq(60L), eq(WorkflowInstanceStatus.PENDING), eq(2),
                eq(WorkflowInstanceStatus.WITHDRAWN), eq(null), any(), any())).thenReturn(1);
        when(workflow.updateApplicationStatus(eq(50L), eq(ApplicationStatus.IN_APPROVAL), eq(1),
                eq(ApplicationStatus.WITHDRAWN), any(), any())).thenReturn(1);
        when(workflow.insertApprovalLog(any())).thenReturn(1);
        when(workflow.completeIdempotencyRecord(eq(101L), any(), any())).thenReturn(1);

        WithdrawApplicationResult result = service.withdraw(applicant, 50,
                new WithdrawApplicationRequest(1, "withdraw-1"));

        assertThat(result.status()).isEqualTo(ApplicationStatus.WITHDRAWN);
        verify(notifications).applicationEvent(7, 50, NotificationType.APPLICATION_WITHDRAWN, "withdraw-1");
        assertThat(result.rowVersion()).isEqualTo(2);
        verify(workflow).cancelTask(eq(81L), eq(71L), any());
        verify(workflow).updateNodeStatus(71, 60, WorkflowNodeStatus.PENDING,
                WorkflowNodeStatus.CANCELLED, LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        verify(workflow).updateNodeStatus(72, 60, WorkflowNodeStatus.WAITING,
                WorkflowNodeStatus.CANCELLED, LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        verify(workflow).insertApprovalLog(any());
    }

    @Test
    void nonApplicantCannotWithdraw() {
        when(workflow.lockApplication(51)).thenReturn(Optional.of(application(
                51, 9, ApplicationType.CUSTOM, ApplicationStatus.IN_APPROVAL, 1)));

        assertThatThrownBy(() -> service.withdraw(applicant, 51,
                new WithdrawApplicationRequest(1, "withdraw-2")))
                .isInstanceOf(ApplicationPortalException.class)
                .extracting(error -> ((ApplicationPortalException) error).reason())
                .isEqualTo(ApplicationPortalException.Reason.ACCESS_DENIED);

        verify(workflow, never()).lockWorkflowInstanceByApplicationId(anyLong());
    }

    @Test
    void terminalCustomApplicationCopiesOnlyBusinessContentIntoIndependentDraft() throws Exception {
        var source = application(90, 7, ApplicationType.CUSTOM, ApplicationStatus.REJECTED, 4);
        when(workflow.lockApplication(90)).thenReturn(Optional.of(source));
        when(portal.findDetailHeader(90)).thenReturn(Optional.of(new ApplicationDetailHeader(
                90, "A90", ApplicationType.CUSTOM, 7, "Original", "remarks", 1200L,
                301L, null, null, ApplicationStatus.REJECTED, 4, "Applicant", "R&D",
                LocalDateTime.now(), LocalDateTime.now(), "REJECTED")));
        when(portal.findPublishedTemplate(301, 3)).thenReturn(Optional.of(
                new PublishedTemplateHeaderRow(301, "Template", 1)));
        when(portal.insertApplication(any())).thenAnswer(invocation -> {
            ApplicationCreateRow row = invocation.getArgument(0);
            var field = ApplicationCreateRow.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(row, 91L);
            return 1;
        });
        when(portal.findCustomFields(90)).thenReturn(List.of(
                new CustomFieldRow(401, "reason", "Reason", "TEXT", true, 1, "Need it")));
        when(portal.insertCustomFieldValue(91, 301, 401, "Need it")).thenReturn(1);

        CreatedApplication copied = service.copyToDraft(applicant, 90);

        assertThat(copied.id()).isEqualTo(91);
        assertThat(copied.status()).isEqualTo(ApplicationStatus.DRAFT);
        ArgumentCaptor<ApplicationCreateRow> row = ArgumentCaptor.forClass(ApplicationCreateRow.class);
        verify(portal).insertApplication(row.capture());
        assertThat(row.getValue().getSourceApplicationId()).isNull();
        assertThat(row.getValue().getCopiedFromApplicationId()).isEqualTo(90);
        verify(workflow, never()).insertWorkflowInstance(any());
        verify(workflow, never()).insertApprovalLog(any());
    }

    @Test
    void terminalProcurementCopyCreatesIndependentItemsAndRemapsChosenQuote() throws Exception {
        var source = application(92, 7, ApplicationType.PROCUREMENT, ApplicationStatus.APPROVED, 4);
        when(workflow.lockApplication(92)).thenReturn(Optional.of(source));
        when(portal.findDetailHeader(92)).thenReturn(Optional.of(new ApplicationDetailHeader(
                92, "A92", ApplicationType.PROCUREMENT, 7, "Equipment", "remarks", 40000L,
                null, null, null, ApplicationStatus.APPROVED, 4, "Applicant", "R&D",
                LocalDateTime.now(), LocalDateTime.now(), "APPROVED")));
        when(portal.insertApplication(any())).thenAnswer(invocation -> {
            ApplicationCreateRow row = invocation.getArgument(0);
            var id = ApplicationCreateRow.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(row, 93L);
            return 1;
        });
        when(portal.findProcurementDetail(92)).thenReturn(Optional.of(new ProcurementDetailRow(
                "reason", java.time.LocalDate.now().plusDays(1), 50000L, false, null)));
        when(portal.insertProcurementDetails(eq(93L), eq("reason"), any(), eq(50000L),
                eq(false), eq(null))).thenReturn(1);
        when(portal.findProcurementItems(92)).thenReturn(List.of(new ProcurementView.Item(
                "Keyboard", "Mechanical", "2.000", "piece", 12000L, 24000L)));
        when(portal.insertProcurementItem(eq(93L), any())).thenReturn(1);
        when(portal.findProcurementQuotes(92)).thenReturn(List.of(
                new ProcurementView.Quote(601, "A", 40000, java.time.LocalDate.now(), true,
                        "lowest", "https://example.test/a"),
                new ProcurementView.Quote(602, "B", 42000, java.time.LocalDate.now(), false,
                        null, "https://example.test/b")));
        when(portal.insertProcurementQuote(eq(93L), any())).thenAnswer(invocation -> {
            ProcurementQuoteRow row = invocation.getArgument(1);
            var id = ProcurementQuoteRow.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(row, row.isSelected() ? 701L : 702L);
            return 1;
        });
        when(portal.setChosenQuote(93, 701L)).thenReturn(1);

        CreatedApplication copied = service.copyToDraft(applicant, 92);

        assertThat(copied.id()).isEqualTo(93);
        assertThat(copied.totalAmountMinor()).isEqualTo(40000L);
        verify(portal).insertProcurementItem(eq(93L), any());
        verify(portal).setChosenQuote(93, 701L);
        verify(portal, never()).deleteProcurementItems(92);
        verify(workflow, never()).insertWorkflowInstance(any());
    }

    @Test
    void terminalTravelCopyCreatesIndependentDetailsCompanionsAndAttachments() throws Exception {
        var source = application(94, 7, ApplicationType.TRAVEL, ApplicationStatus.APPROVED, 3);
        when(workflow.lockApplication(94)).thenReturn(Optional.of(source));
        when(portal.findDetailHeader(94)).thenReturn(Optional.of(new ApplicationDetailHeader(
                94, "A94", ApplicationType.TRAVEL, 7, "Trip", "notes", 12345L,
                null, null, null, ApplicationStatus.APPROVED, 3, "Applicant", "R&D",
                LocalDateTime.now(), LocalDateTime.now(), "APPROVED")));
        when(portal.insertApplication(any())).thenAnswer(invocation -> {
            ApplicationCreateRow row = invocation.getArgument(0);
            var id = ApplicationCreateRow.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(row, 95L);
            return 1;
        });
        when(portal.copyTravelDetails(94, 95)).thenReturn(1);
        when(portal.copyTravelCompanions(94, 95)).thenReturn(2);

        CreatedApplication copied = service.copyToDraft(applicant, 94);

        assertThat(copied.id()).isEqualTo(95);
        assertThat(copied.status()).isEqualTo(ApplicationStatus.DRAFT);
        verify(portal).copyTravelDetails(94, 95);
        verify(portal).copyTravelCompanions(94, 95);
        verify(attachments).copyApplicationAttachments(94, 95, 7, java.util.Map.of());
        verify(portal, never()).deleteTravelDetails(94);
    }

    @Test
    void updatesReimbursementDraftWithExactTotalAndReplacesExpenseRowsAndReceiptBindings() throws Exception {
        when(workflow.lockApplication(96)).thenReturn(Optional.of(application(
                96, 7, ApplicationType.REIMBURSEMENT, ApplicationStatus.DRAFT, 2)));
        when(portal.updateReimbursementDraftHeader(96, 2, "Reimbursement", "notes", 3000L, null)).thenReturn(1);
        when(portal.updateReimbursementDetails(96, null, "Expense report", null)).thenReturn(1);
        when(portal.insertExpenseItem(eq(96L), any())).thenAnswer(invocation -> {
            ExpenseItemRow row = invocation.getArgument(1);
            var id = ExpenseItemRow.class.getDeclaredField("id"); id.setAccessible(true); id.set(row, 1101L);
            return 1;
        });

        CreatedApplication result = service.updateReimbursement(applicant, 96, 2, reimbursementRequest());

        assertThat(result.rowVersion()).isEqualTo(3);
        assertThat(result.totalAmountMinor()).isEqualTo(3000L);
        verify(portal).deleteReimbursementReceipts(96);
        verify(portal).deleteExpenseItems(96);
        verify(portal).insertExpenseItem(eq(96L), any());
        verify(attachments).bindReceipt(eq(applicant), eq(96L), any());
    }

    @Test
    void terminalReimbursementCopyCreatesIndependentExpensesAndReceiptFiles() throws Exception {
        var source = application(97, 7, ApplicationType.REIMBURSEMENT, ApplicationStatus.REJECTED, 4);
        when(workflow.lockApplication(97)).thenReturn(Optional.of(source));
        when(portal.findDetailHeader(97)).thenReturn(Optional.of(new ApplicationDetailHeader(
                97, "A97", ApplicationType.REIMBURSEMENT, 7, "Reimbursement", "notes", 3000L,
                null, null, null, ApplicationStatus.REJECTED, 4, "Applicant", "R&D",
                LocalDateTime.now(), LocalDateTime.now(), "REJECTED")));
        when(portal.findReimbursementDetail(97)).thenReturn(Optional.of(
                new edu.zju.approval.application.draft.ReimbursementDetails(97, 500L, "Expense report",
                        edu.zju.approval.application.draft.ReimbursementBudgetPolicy.WARN_ONLY, null)));
        when(portal.insertApplication(any())).thenAnswer(invocation -> {
            ApplicationCreateRow row = invocation.getArgument(0);
            var id = ApplicationCreateRow.class.getDeclaredField("id"); id.setAccessible(true); id.set(row, 98L);
            return 1;
        });
        when(portal.copyReimbursementDetails(97, 98)).thenReturn(1);
        when(portal.findExpenseItems(97)).thenReturn(List.of(
                new edu.zju.approval.application.draft.ExpenseItem(801, 97, "MEALS",
                        java.time.LocalDate.now().minusDays(1), 1000, "Meal", true, "No receipt", 1),
                new edu.zju.approval.application.draft.ExpenseItem(802, 97, "TRANSPORT",
                        java.time.LocalDate.now().minusDays(1), 2000, "Taxi", false, null, 2)));
        when(portal.copyExpenseItems(97, 98)).thenReturn(2);

        CreatedApplication copied = service.copyToDraft(applicant, 97);

        assertThat(copied.id()).isEqualTo(98);
        assertThat(copied.status()).isEqualTo(ApplicationStatus.DRAFT);
        ArgumentCaptor<ApplicationCreateRow> copiedHeader = ArgumentCaptor.forClass(ApplicationCreateRow.class);
        verify(portal).insertApplication(copiedHeader.capture());
        assertThat(copiedHeader.getValue().getSourceApplicationId()).isEqualTo(500L);
        assertThat(copiedHeader.getValue().getCopiedFromApplicationId()).isEqualTo(97L);
        verify(portal).copyReimbursementDetails(97, 98);
        verify(portal).copyExpenseItems(97, 98);
        verify(attachments).copyApplicationAttachments(97, 98, 7, java.util.Map.of());
        verify(portal, never()).deleteExpenseItems(97);
        verify(workflow, never()).insertWorkflowInstance(any());
    }

    private static LockedApplication application(long id, long owner, ApplicationType type,
                                                 ApplicationStatus status, int version) {
        return new LockedApplication(id, "A" + id, type, owner, 3, status,
                type == ApplicationType.CUSTOM ? 301L : null, null, version,
                status == ApplicationStatus.DRAFT ? null : LocalDateTime.now());
    }

    private static LockedWorkflowNode node(long id, long instanceId, int sequence,
                                           WorkflowNodeStatus status) {
        return new LockedWorkflowNode(id, instanceId, sequence, "Node " + sequence,
                ApprovalMode.SINGLE, true, "{}", "hash", SnapshotPersistenceState.READY,
                status, null);
    }

    private static CreateProcurementRequest procurementRequest() {
        return new CreateProcurementRequest("title", null, "reason", java.time.LocalDate.now().plusDays(1),
                1000, false, null,
                List.of(new CreateProcurementRequest.Item("item", null, java.math.BigDecimal.ONE, "unit", 100)),
                List.of(new CreateProcurementRequest.Quote("A", 100, java.time.LocalDate.now(), true, null, null),
                        new CreateProcurementRequest.Quote("B", 110, java.time.LocalDate.now(), false, null, null)));
    }

    private static CreateTravelRequest travelRequest() {
        return new CreateTravelRequest("Trip", "notes", "Customer visit", "Hangzhou", "Shanghai",
                LocalDateTime.of(2026, 12, 14, 9, 0), LocalDateTime.of(2026, 12, 15, 17, 0),
                12345, edu.zju.approval.application.draft.TransportMode.RAIL, null,
                List.of(new CreateTravelRequest.Companion(
                        edu.zju.approval.application.draft.TravelCompanionType.TEXT, null, "Guest")),
                List.of(101L));
    }

    private static CreateReimbursementRequest reimbursementRequest() {
        return new CreateReimbursementRequest("Reimbursement", "notes", "Expense report", null, null,
                List.of(new CreateReimbursementRequest.Expense(ExpenseType.MEALS,
                        java.time.LocalDate.now().minusDays(1), new java.math.BigDecimal("30.00"),
                        "Meal", false, null,
                        List.of(new CreateReimbursementRequest.Receipt(101L, "R-101")))));
    }
}
