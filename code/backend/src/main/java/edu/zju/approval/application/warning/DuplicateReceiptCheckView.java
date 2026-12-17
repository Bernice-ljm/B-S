package edu.zju.approval.application.warning;

import edu.zju.approval.application.domain.ApplicationStatus;

import java.time.LocalDateTime;
import java.util.List;

public record DuplicateReceiptCheckView(boolean available,
                                        String message,
                                        List<Warning> warnings) {
    public DuplicateReceiptCheckView {
        warnings = List.copyOf(warnings);
    }

    public static DuplicateReceiptCheckView available(List<Warning> warnings) {
        return new DuplicateReceiptCheckView(true, null, warnings);
    }

    public static DuplicateReceiptCheckView unavailable() {
        return new DuplicateReceiptCheckView(false,
                "Duplicate receipt candidate check is temporarily unavailable", List.of());
    }

    public record Warning(long attachmentId,
                          List<DuplicateReceiptMatchReason> matchReasons,
                          int candidateApplicationCount,
                          List<CandidateSummary> candidates) {
        public Warning {
            matchReasons = List.copyOf(matchReasons);
            candidates = List.copyOf(candidates);
        }
    }

    public record CandidateSummary(ApplicationStatus status,
                                   LocalDateTime submittedAt,
                                   List<DuplicateReceiptMatchReason> matchReasons) {
        public CandidateSummary {
            matchReasons = List.copyOf(matchReasons);
        }
    }
}
