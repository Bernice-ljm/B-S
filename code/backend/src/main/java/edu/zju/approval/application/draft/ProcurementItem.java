package edu.zju.approval.application.draft;

import java.math.BigDecimal;

public record ProcurementItem(long id, long procurementId, String itemName,
                              String specification, BigDecimal quantity, String unit,
                              long unitPriceMinor, long lineTotalMinor, int sequenceNo) {
}
