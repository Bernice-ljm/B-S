package edu.zju.approval.application.web;

import java.time.LocalDate;

public final class ProcurementQuoteRow {
    private Long id;
    private final String supplierName;
    private final long quoteTotalMinor;
    private final LocalDate quotedAt;
    private final boolean selected;
    private final String selectionReason;
    private final String purchaseUrl;

    public ProcurementQuoteRow(String supplierName, long quoteTotalMinor, LocalDate quotedAt,
                               boolean selected, String selectionReason, String purchaseUrl) {
        this.supplierName = supplierName; this.quoteTotalMinor = quoteTotalMinor;
        this.quotedAt = quotedAt; this.selected = selected;
        this.selectionReason = selectionReason; this.purchaseUrl = purchaseUrl;
    }
    public Long getId() { return id; }
    public String getSupplierName() { return supplierName; }
    public long getQuoteTotalMinor() { return quoteTotalMinor; }
    public LocalDate getQuotedAt() { return quotedAt; }
    public boolean isSelected() { return selected; }
    public String getSelectionReason() { return selectionReason; }
    public String getPurchaseUrl() { return purchaseUrl; }
}
