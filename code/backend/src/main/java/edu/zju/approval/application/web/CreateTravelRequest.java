package edu.zju.approval.application.web;

import edu.zju.approval.application.draft.TravelCompanionType;
import edu.zju.approval.application.draft.TransportMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

public record CreateTravelRequest(
        @NotNull @Size(max = 200) String title,
        @Size(max = 2000) String remarks,
        @NotNull @Size(max = 5000) String purpose,
        @NotNull @Size(max = 160) String origin,
        @NotNull @Size(max = 160) String destination,
        @NotNull LocalDateTime startAt,
        @NotNull LocalDateTime endAt,
        @PositiveOrZero long budgetMinor,
        TransportMode transportMode,
        @Size(max = 200) String transportModeNote,
        @NotNull @Size(max = 20) List<@Valid Companion> companions,
        @NotNull @Size(max = 100) List<@Positive Long> attachmentIds) {

    public record Companion(
            @NotNull TravelCompanionType companionType,
            @Positive Long companionUserId,
            @Size(max = 120) String companionName) { }
}
