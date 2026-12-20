package edu.zju.approval.attachment;

import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.auth.AuthenticatedUser;
import edu.zju.approval.authorization.ResourceAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AttachmentServiceTests {
    @TempDir Path root;
    AttachmentMapper mapper;
    ResourceAuthorizationService authorization;
    AttachmentService service;
    AuthenticatedUser actor;

    @BeforeEach void setUp() {
        mapper = mock(AttachmentMapper.class);
        authorization = mock(ResourceAuthorizationService.class);
        service = new AttachmentService(mapper, new LocalAttachmentStorage(root), authorization, 20);
        actor = new AuthenticatedUser(7, "alice", "Alice", 3L, Set.of("EMPLOYEE"), "ACTIVE");
    }

    @Test void ownerCanBindOwnUnboundAttachmentToOwnedDraft() {
        when(mapper.lockDraftTarget(10)).thenReturn(Optional.of(draft(7, ApplicationStatus.DRAFT)));
        when(mapper.lockById(20)).thenReturn(Optional.of(attachment(20, 7)));
        when(mapper.findBoundApplicationIds(20)).thenReturn(List.of());
        when(mapper.insertBind(10, 20, "APPLICATION", null)).thenReturn(1);
        AttachmentView result = service.bind(actor, 10,
                new AttachmentBindingRequest(20L, AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null));
        assertEquals(20, result.id());
        verify(mapper).insertBind(10, 20, "APPLICATION", null);
    }

    @Test void anotherUsersAttachmentCannotBeCaptured() {
        when(mapper.lockDraftTarget(10)).thenReturn(Optional.of(draft(7, ApplicationStatus.DRAFT)));
        when(mapper.lockById(20)).thenReturn(Optional.of(attachment(20, 8)));
        assertEquals(AttachmentException.Reason.ACCESS_DENIED, assertThrows(AttachmentException.class,
                () -> service.bind(actor, 10, new AttachmentBindingRequest(20L,
                        AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null))).reason());
        verify(mapper, never()).insertBind(anyLong(), anyLong(), anyString(), any());
    }

    @Test void submittedApplicationCannotChangeAttachmentRelationship() {
        when(mapper.lockDraftTarget(10)).thenReturn(Optional.of(draft(7, ApplicationStatus.IN_APPROVAL)));
        assertEquals(AttachmentException.Reason.NOT_DRAFT, assertThrows(AttachmentException.class,
                () -> service.unbind(actor, 10, 20)).reason());
        verify(mapper, never()).deleteBind(anyLong(), anyLong());
    }

    @Test void nonOwnerCannotLearnSubmittedApplicationAttachmentState() {
        when(mapper.lockDraftTarget(10)).thenReturn(Optional.of(draft(8, ApplicationStatus.APPROVED)));
        assertEquals(AttachmentException.Reason.ACCESS_DENIED, assertThrows(AttachmentException.class,
                () -> service.bind(actor, 10, new AttachmentBindingRequest(20L,
                        AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null))).reason());
        verify(mapper, never()).lockById(anyLong());
        verify(mapper, never()).insertBind(anyLong(), anyLong(), anyString(), any());
    }

    @Test void attachmentBoundToAnotherApplicationCannotBeCaptured() {
        when(mapper.lockDraftTarget(10)).thenReturn(Optional.of(draft(7, ApplicationStatus.DRAFT)));
        when(mapper.lockById(20)).thenReturn(Optional.of(attachment(20, 7)));
        when(mapper.findBoundApplicationIds(20)).thenReturn(List.of(99L));
        assertEquals(AttachmentException.Reason.ALREADY_BOUND, assertThrows(AttachmentException.class,
                () -> service.bind(actor, 10, new AttachmentBindingRequest(20L,
                        AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null))).reason());
    }

    @Test void applicationAttachmentCountLimitIsEnforcedBeforeBinding() {
        when(mapper.lockDraftTarget(10)).thenReturn(Optional.of(draft(7, ApplicationStatus.DRAFT)));
        when(mapper.lockById(20)).thenReturn(Optional.of(attachment(20, 7)));
        when(mapper.findBoundApplicationIds(20)).thenReturn(List.of());
        when(mapper.countApplicationAttachments(10)).thenReturn(20L);
        AttachmentException error = assertThrows(AttachmentException.class, () -> service.bind(actor, 10,
                new AttachmentBindingRequest(20L, AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null)));
        assertEquals(AttachmentException.Reason.LIMIT_EXCEEDED, error.reason());
        verify(mapper, never()).insertBind(anyLong(), anyLong(), anyString(), any());
    }

    @Test void applicationAttachmentTotalLimitIsEnforcedBeforeBinding() {
        when(mapper.lockDraftTarget(10)).thenReturn(Optional.of(draft(7, ApplicationStatus.DRAFT)));
        when(mapper.lockById(20)).thenReturn(Optional.of(attachment(20, 7)));
        when(mapper.findBoundApplicationIds(20)).thenReturn(List.of());
        when(mapper.sumApplicationAttachmentBytes(10)).thenReturn(50L * 1024 * 1024);
        AttachmentException error = assertThrows(AttachmentException.class, () -> service.bind(actor, 10,
                new AttachmentBindingRequest(20L, AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null)));
        assertEquals(AttachmentException.Reason.LIMIT_EXCEEDED, error.reason());
    }

    @Test void unauthorizedBoundDownloadUsesNonEnumeratingNotFound() {
        when(mapper.findById(20)).thenReturn(Optional.of(attachment(20, 8)));
        when(mapper.hasAnyReference(20)).thenReturn(1);
        when(authorization.canDownloadAttachment(20)).thenReturn(false);
        assertEquals(AttachmentException.Reason.NOT_FOUND, assertThrows(AttachmentException.class,
                () -> service.download(actor, 20)).reason());
    }

    @Test void copiedQuoteAttachmentGetsIndependentBytesAndRemappedQuoteBinding() throws Exception {
        byte[] bytes = "%PDF-1.7\nquote\n%%EOF".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        String sourceKey = "00000000-0000-0000-0000-000000000001.pdf";
        Files.write(root.resolve(sourceKey), bytes);
        String sha256 = java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        when(mapper.findCopySources(10)).thenReturn(List.of(new AttachmentCopySource(
                20, 7, sourceKey, "quote.pdf", "application/pdf", bytes.length, sha256,
                LocalDateTime.now(), "QUOTE", 31L, null, null, null, null)));
        when(mapper.insert(any())).thenAnswer(invocation -> {
            AttachmentRow row = invocation.getArgument(0);
            var id = AttachmentRow.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(row, 21L);
            return 1;
        });
        when(mapper.insertBind(11, 21, "QUOTE", 41L)).thenReturn(1);

        service.copyApplicationAttachments(10, 11, 7, java.util.Map.of(31L, 41L));

        verify(mapper).insertBind(11, 21, "QUOTE", 41L);
        assertEquals(2, Files.list(root).count());
    }

    @Test void copiedReimbursementReceiptGetsIndependentFileAndExpenseSequenceBinding() throws Exception {
        byte[] bytes = "%PDF-1.7\nreceipt\n%%EOF".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        String sourceKey = "00000000-0000-0000-0000-000000000002.pdf";
        Files.write(root.resolve(sourceKey), bytes);
        String sha256 = java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        when(mapper.findCopySources(12)).thenReturn(List.of(new AttachmentCopySource(
                22, 7, sourceKey, "receipt.pdf", "application/pdf", bytes.length, sha256,
                LocalDateTime.now(), "RECEIPT", null, null, null, 2, "INV-22")));
        when(mapper.insert(any())).thenAnswer(invocation -> {
            AttachmentRow row = invocation.getArgument(0);
            var id = AttachmentRow.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(row, 23L);
            return 1;
        });
        when(mapper.insertReceiptByExpenseSequence(13, 2, 23, "INV-22")).thenReturn(1);

        service.copyApplicationAttachments(12, 13, 7, java.util.Map.of());

        verify(mapper).insertReceiptByExpenseSequence(13, 2, 23, "INV-22");
        assertEquals(2, Files.list(root).count());
        byte[] copied = Files.readAllBytes(root.resolve(mapperArgumentStorageKey()));
        assertArrayEquals(bytes, copied);
    }

    private String mapperArgumentStorageKey() {
        var captor = org.mockito.ArgumentCaptor.forClass(AttachmentRow.class);
        verify(mapper).insert(captor.capture());
        return captor.getValue().getStorageKey();
    }

    private static AttachmentDraftTarget draft(long owner, ApplicationStatus status) {
        return new AttachmentDraftTarget(10, owner, status, "PROCUREMENT", null);
    }
    private static AttachmentRecord attachment(long id, long uploader) {
        return new AttachmentRecord(id, uploader, "00000000-0000-0000-0000-000000000000.pdf",
                "quote.pdf", "application/pdf", 10, "0".repeat(64), LocalDateTime.now());
    }
}
