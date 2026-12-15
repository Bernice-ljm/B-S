package edu.zju.approval.application.web;

import edu.zju.approval.application.draft.TravelCompanionType;
import edu.zju.approval.application.draft.TransportMode;

import java.time.LocalDateTime;
import java.util.List;

public record TravelView(String purpose, String origin, String destination,
                         LocalDateTime startAt, LocalDateTime endAt,
                         long budgetMinor, int durationDays,
                         TransportMode transportMode, String transportModeNote,
                         List<Companion> companions) {
    public record Companion(long id, int sequenceNo, TravelCompanionType companionType,
                            Long companionUserId, String companionName) { }
}
