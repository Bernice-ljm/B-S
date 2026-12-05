package edu.zju.approval.application.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CreateProcurementRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 2000) String remarks,
        @NotBlank @Size(max = 5000) String reason,
        @NotNull @FutureOrPresent LocalDate expectedDate,
        @PositiveOrZero long budgetMinor,
        boolean singleSource,
        @Size(max = 1000) String singleSourceReason,
        @NotEmpty @Size(min = 2, max = 100) List<@Valid Item> items,
        @NotEmpty @Size(max = 20) List<@Valid Quote> quotes) {

    public record Item(@NotBlank @Size(max = 160) String itemName,
                       @Size(max = 500) String specification,
                       @NotNull @DecimalMin(value = "0", inclusive = false)
                       @Digits(integer = 9, fraction = 3) BigDecimal quantity,
                       @NotBlank @Size(max = 32) String unit,
                       @PositiveOrZero long unitPriceMinor) { }

    public record Quote(@NotBlank @Size(max = 160) String supplierName,
                        @PositiveOrZero long quoteTotalMinor,
                        @NotNull LocalDate quotedAt,
                        boolean selected,
                        @Size(max = 1000) String selectionReason,
                        @Size(max = 2048) String purchaseUrl) { }
}
