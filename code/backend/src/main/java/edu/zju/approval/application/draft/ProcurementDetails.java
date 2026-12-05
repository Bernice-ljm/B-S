package edu.zju.approval.application.draft;

import java.time.LocalDate;

public record ProcurementDetails(long applicationId, String reason, LocalDate expectedDate,
                                 long budgetMinor, Long chosenQuoteId, Boolean singleSource,
                                 String singleSourceReason) {
}
