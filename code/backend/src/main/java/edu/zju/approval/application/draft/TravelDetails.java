package edu.zju.approval.application.draft;

import java.time.LocalDateTime;

public record TravelDetails(long applicationId, String purpose, String origin,
                            String destination, LocalDateTime startAt, LocalDateTime endAt,
                            long budgetMinor, int durationDays, TransportMode transportMode,
                            String transportModeNote) {
}
