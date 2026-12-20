package edu.zju.approval.application.web;

import edu.zju.approval.application.draft.TransportMode;
import edu.zju.approval.application.draft.TravelCompanionType;
import edu.zju.approval.application.domain.ApplicationStatus;
import edu.zju.approval.application.domain.ApplicationType;
import edu.zju.approval.attachment.AttachmentBindingRequest;
import edu.zju.approval.attachment.AttachmentService;
import edu.zju.approval.auth.AuthenticatedUser;
import edu.zju.approval.workflow.submission.WorkflowSubmissionService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TravelApplicationServiceTests {
    private final ApplicationPortalMapper mapper = mock(ApplicationPortalMapper.class);
    private final AttachmentService attachments = mock(AttachmentService.class);
    private final ApplicationPortalService service = new ApplicationPortalService(
            mapper, mock(WorkflowSubmissionService.class), attachments);
    private final AuthenticatedUser applicant = new AuthenticatedUser(
            7, "applicant", "Applicant", 3L, Set.of("EMPLOYEE"), "ACTIVE");

    @Test
    void createsTravelDraftWithServerCalculatedDurationAndCompanionSnapshot() throws Exception {
        when(mapper.findActiveTravelCompanion(8)).thenReturn(Optional.of(
                new TravelCompanionOption(8, "colleague", "Current Colleague Name")));
        when(mapper.insertApplication(any())).thenAnswer(invocation -> {
            ApplicationCreateRow row = invocation.getArgument(0);
            var id = ApplicationCreateRow.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(row, 41L);
            return 1;
        });
        when(mapper.insertTravelDetails(eq(41L), eq("Customer visit"), eq("Hangzhou"),
                eq("Shanghai"), any(), any(), eq(12345L), eq(2), eq(TransportMode.RAIL), eq(null)))
                .thenReturn(1);
        when(mapper.insertTravelCompanion(eq(41L), any())).thenReturn(1);

        CreatedApplication result = service.createTravel(applicant, request());

        assertThat(result.id()).isEqualTo(41);
        assertThat(result.totalAmountMinor()).isEqualTo(12345L);
        ArgumentCaptor<TravelCompanionRow> companion = ArgumentCaptor.forClass(TravelCompanionRow.class);
        verify(mapper, org.mockito.Mockito.times(2)).insertTravelCompanion(eq(41L), companion.capture());
        assertThat(companion.getAllValues()).containsExactly(
                new TravelCompanionRow(1, TravelCompanionType.SYSTEM_USER, 8L, "Current Colleague Name"),
                new TravelCompanionRow(2, TravelCompanionType.TEXT, null, "External Guest"));
        verify(attachments).bind(applicant, 41L, new AttachmentBindingRequest(
                101L, AttachmentBindingRequest.AttachmentPurpose.APPLICATION, null));
    }

    @Test
    void rejectsInvalidPeriodBeforeAnyPersistence() {
        CreateTravelRequest invalid = new CreateTravelRequest("Trip", null, "Visit", "A", "B",
                LocalDateTime.of(2026, 12, 15, 10, 0),
                LocalDateTime.of(2026, 12, 14, 18, 0), 0, TransportMode.RAIL, null,
                List.of(), List.of());

        assertThatThrownBy(() -> service.createTravel(applicant, invalid))
                .isInstanceOf(ApplicationPortalException.class)
                .extracting(error -> ((ApplicationPortalException) error).reason())
                .isEqualTo(ApplicationPortalException.Reason.INVALID_REQUEST);
        verify(mapper, never()).insertApplication(any());
    }

    @Test
    void rejectsSelfDuplicateInactiveAndSpoofedSystemCompanions() {
        CreateTravelRequest self = requestWithCompanions(List.of(
                new CreateTravelRequest.Companion(TravelCompanionType.SYSTEM_USER, 7L, null)));
        assertInvalid(self);

        CreateTravelRequest duplicate = requestWithCompanions(List.of(
                new CreateTravelRequest.Companion(TravelCompanionType.SYSTEM_USER, 8L, null),
                new CreateTravelRequest.Companion(TravelCompanionType.SYSTEM_USER, 8L, null)));
        when(mapper.findActiveTravelCompanion(8)).thenReturn(Optional.of(
                new TravelCompanionOption(8, "colleague", "Colleague")));
        assertInvalid(duplicate);

        CreateTravelRequest inactive = requestWithCompanions(List.of(
                new CreateTravelRequest.Companion(TravelCompanionType.SYSTEM_USER, 9L, null)));
        when(mapper.findActiveTravelCompanion(9)).thenReturn(Optional.empty());
        assertInvalid(inactive);

        CreateTravelRequest spoofed = requestWithCompanions(List.of(
                new CreateTravelRequest.Companion(TravelCompanionType.SYSTEM_USER, 8L, "Fake Name")));
        assertInvalid(spoofed);
    }

    @Test
    void enforcesOtherTransportNoteAndUniqueAttachmentIds() {
        CreateTravelRequest missingNote = new CreateTravelRequest("Trip", null, "Visit", "A", "B",
                LocalDateTime.of(2026, 12, 14, 8, 0), LocalDateTime.of(2026, 12, 14, 18, 0),
                0, TransportMode.OTHER, null, List.of(), List.of());
        assertInvalid(missingNote);

        CreateTravelRequest duplicateAttachments = new CreateTravelRequest("Trip", null, "Visit", "A", "B",
                LocalDateTime.of(2026, 12, 14, 8, 0), LocalDateTime.of(2026, 12, 14, 18, 0),
                0, TransportMode.RAIL, null, List.of(), List.of(101L, 101L));
        assertInvalid(duplicateAttachments);
    }

    @Test
    void returnsTravelDetailsOnlyToAnApplicationParticipant() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 14, 9, 0);
        LocalDateTime end = LocalDateTime.of(2026, 12, 15, 17, 0);
        when(mapper.findDetailHeader(41)).thenReturn(Optional.of(new ApplicationDetailHeader(
                41, "A41", ApplicationType.TRAVEL, 7, "Trip", "notes", 12345L,
                null, null, null, ApplicationStatus.DRAFT, 0, "Applicant", "R&D",
                null, start.minusDays(1), null)));
        when(mapper.isParticipant(41, 7)).thenReturn(true);
        when(mapper.findTravelDetail(41)).thenReturn(Optional.of(new TravelDetailRow(
                "Customer visit", "Hangzhou", "Shanghai", start, end, 12345,
                2, TransportMode.RAIL, null)));
        when(mapper.findTravelCompanions(41)).thenReturn(List.of(new TravelView.Companion(
                501, 1, TravelCompanionType.TEXT, null, "Guest")));

        ApplicationDetails details = service.details(applicant, 41);

        assertThat(details.travel().durationDays()).isEqualTo(2);
        assertThat(details.travel().companions()).extracting(TravelView.Companion::companionName)
                .containsExactly("Guest");

        when(mapper.isParticipant(41, 7)).thenReturn(false);
        assertThatThrownBy(() -> service.details(applicant, 41))
                .isInstanceOf(ApplicationPortalException.class)
                .extracting(error -> ((ApplicationPortalException) error).reason())
                .isEqualTo(ApplicationPortalException.Reason.ACCESS_DENIED);
    }

    private void assertInvalid(CreateTravelRequest request) {
        assertThatThrownBy(() -> service.createTravel(applicant, request))
                .isInstanceOf(ApplicationPortalException.class)
                .extracting(error -> ((ApplicationPortalException) error).reason())
                .isEqualTo(ApplicationPortalException.Reason.INVALID_REQUEST);
    }

    private static CreateTravelRequest request() {
        return requestWithCompanions(List.of(
                new CreateTravelRequest.Companion(TravelCompanionType.SYSTEM_USER, 8L, null),
                new CreateTravelRequest.Companion(TravelCompanionType.TEXT, null, " External Guest ")));
    }

    private static CreateTravelRequest requestWithCompanions(List<CreateTravelRequest.Companion> companions) {
        return new CreateTravelRequest(" Trip ", " notes ", " Customer visit ", " Hangzhou ",
                " Shanghai ", LocalDateTime.of(2026, 12, 14, 9, 0),
                LocalDateTime.of(2026, 12, 15, 17, 0), 12345, TransportMode.RAIL, null,
                companions, List.of(101L));
    }
}
