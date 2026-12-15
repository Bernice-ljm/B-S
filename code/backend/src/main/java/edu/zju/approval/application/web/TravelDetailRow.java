package edu.zju.approval.application.web;

import edu.zju.approval.application.draft.TransportMode;

import java.time.LocalDateTime;

public record TravelDetailRow(String purpose, String origin, String destination,
                              LocalDateTime startAt, LocalDateTime endAt,
                              long budgetMinor, int durationDays,
                              TransportMode transportMode, String transportModeNote) { }
