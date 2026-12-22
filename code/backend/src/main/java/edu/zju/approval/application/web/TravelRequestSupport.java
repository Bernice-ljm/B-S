package edu.zju.approval.application.web;

import edu.zju.approval.application.draft.TransportMode;
import edu.zju.approval.application.draft.TravelCompanionType;
import edu.zju.approval.auth.AuthenticatedUser;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

final class TravelRequestSupport {
    private TravelRequestSupport() { }

    static PreparedTravel prepare(AuthenticatedUser actor, CreateTravelRequest request,
                                  ApplicationPortalMapper mapper) {
        if (request.endAt().isBefore(request.startAt())) {
            invalid("travel end must not precede start");
        }
        long duration = ChronoUnit.DAYS.between(request.startAt().toLocalDate(),
                request.endAt().toLocalDate()) + 1;
        if (duration <= 0 || duration > Integer.MAX_VALUE) {
            invalid("travel duration exceeds the supported natural-day range");
        }
        String transportNote = trimToNull(request.transportModeNote());
        if (request.transportMode() == TransportMode.OTHER && transportNote == null) {
            invalid("other transport mode requires a note");
        }
        if (request.transportMode() != TransportMode.OTHER && transportNote != null) {
            invalid("transport mode note is only valid for OTHER");
        }

        var companions = new ArrayList<TravelCompanionRow>();
        var systemUsers = new HashSet<Long>();
        for (int index = 0; index < request.companions().size(); index++) {
            var companion = request.companions().get(index);
            if (companion.companionType() == TravelCompanionType.SYSTEM_USER) {
                if (companion.companionUserId() == null || trimToNull(companion.companionName()) != null) {
                    invalid("system-user companion requires only companionUserId");
                }
                if (companion.companionUserId() == actor.userId()) {
                    invalid("the applicant cannot also be a travel companion");
                }
                if (!systemUsers.add(companion.companionUserId())) {
                    invalid("system-user companions must be unique");
                }
                var user = mapper.findActiveTravelCompanion(companion.companionUserId())
                        .orElseThrow(() -> new ApplicationPortalException(
                                ApplicationPortalException.Reason.INVALID_REQUEST,
                                "system-user companion is unavailable"));
                companions.add(new TravelCompanionRow(index + 1, companion.companionType(),
                        user.id(), user.fullName()));
            } else {
                String name = trimToNull(companion.companionName());
                if (companion.companionUserId() != null || name == null) {
                    invalid("text companion requires only companionName");
                }
                companions.add(new TravelCompanionRow(index + 1, companion.companionType(), null, name));
            }
        }

        var attachmentIds = List.copyOf(request.attachmentIds());
        if (new HashSet<>(attachmentIds).size() != attachmentIds.size()) {
            invalid("attachment IDs must be unique");
        }
        return new PreparedTravel(trim(request.title()), trimToNull(request.remarks()),
                trim(request.purpose()), trim(request.origin()), trim(request.destination()),
                request.startAt(), request.endAt(), request.budgetMinor(), (int) duration,
                request.transportMode(), transportNote, List.copyOf(companions), attachmentIds);
    }

    private static String trim(String value) {
        return value.trim();
    }
    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
    private static void invalid(String message) {
        throw new ApplicationPortalException(ApplicationPortalException.Reason.INVALID_REQUEST, message);
    }

    record PreparedTravel(String title, String remarks, String purpose, String origin,
                          String destination, java.time.LocalDateTime startAt,
                          java.time.LocalDateTime endAt, long budgetMinor, int durationDays,
                          TransportMode transportMode, String transportModeNote,
                          List<TravelCompanionRow> companions, List<Long> attachmentIds) { }
}
