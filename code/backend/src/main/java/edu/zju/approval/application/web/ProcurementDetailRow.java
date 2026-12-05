package edu.zju.approval.application.web;

import java.time.LocalDate;

public record ProcurementDetailRow(String reason, LocalDate expectedDate, long budgetMinor,
                                   Boolean singleSource, String singleSourceReason) { }
