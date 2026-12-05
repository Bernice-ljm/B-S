package edu.zju.approval.application.web;

import java.math.BigDecimal;

public record ProcurementItemRow(String itemName, String specification, BigDecimal quantity,
                                 String unit, long unitPriceMinor, long lineTotalMinor,
                                 int sequenceNo) { }
