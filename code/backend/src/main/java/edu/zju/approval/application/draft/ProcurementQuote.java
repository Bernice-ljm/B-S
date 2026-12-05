package edu.zju.approval.application.draft;

import java.time.LocalDate;

public record ProcurementQuote(long id, long procurementId, String supplierName,
                               long quoteTotalMinor, LocalDate quotedAt, boolean selected,
                               String selectionReason, String purchaseUrl) {
}
