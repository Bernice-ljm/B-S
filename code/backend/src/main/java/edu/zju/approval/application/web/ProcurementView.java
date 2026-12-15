package edu.zju.approval.application.web;

import java.time.LocalDate;
import java.util.List;

public record ProcurementView(String reason, LocalDate expectedDate, long budgetMinor,
                              Boolean singleSource, String singleSourceReason,
                              List<Item> items, List<Quote> quotes) {
    public record Item(String itemName, String specification, String quantity, String unit,
                       long unitPriceMinor, long lineTotalMinor) { }
    public record Quote(long id, String supplierName, long quoteTotalMinor, LocalDate quotedAt,
                        boolean selected, String selectionReason, String purchaseUrl) { }
}
