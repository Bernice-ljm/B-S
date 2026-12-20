package edu.zju.approval.receipt.ocr;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReceiptOcrServiceTests {
    @Test
    void extractsEnglishLabelsProducedByTheAcceptanceOcrFixture() {
        var fields = ReceiptOcrService.extract("""
                INVOICE
                Invoice No: INV20261219001
                Invoice Code: 330022001111
                Invoice Date: 2026-12-19
                Seller: Synthetic Office Supplies
                Buyer: Synthetic Research Department
                Total: $ 1234.56
                """);

        assertThat(fields).containsEntry("receiptNo", "INV20261219001")
                .containsEntry("invoiceCode", "330022001111")
                .containsEntry("invoiceDate", "2026-12-19")
                .containsEntry("amount", "1234.56")
                .containsEntry("sellerName", "Synthetic Office Supplies")
                .containsEntry("buyerName", "Synthetic Research Department");
    }

    @Test
    void extractsTheSupportedInvoiceFieldsFromRealOcrText() {
        var fields = ReceiptOcrService.extract("""
                增值税电子普通发票
                发票代码：033002200111
                发票号码：A123456789
                开票日期：2026年12月19日
                购买方名称：虚构研发中心
                销售方名称：示例办公用品商店
                价税合计（小写） ¥ 1234.56
                """);

        assertThat(fields).containsEntry("receiptNo", "A123456789")
                .containsEntry("invoiceCode", "033002200111")
                .containsEntry("invoiceDate", "2026年12月19日")
                .containsEntry("amount", "1234.56")
                .containsEntry("buyerName", "虚构研发中心")
                .containsEntry("sellerName", "示例办公用品商店");
    }

    @Test
    void confirmationNormalizesOptionalFieldsAndRequiresAReceiptNumber() {
        var values = ReceiptOcrService.normalize(new ReceiptOcrModels.Confirm(
                " INV-20261219 ", "2026-12-19", "1234.56", "033002200111",
                "示例销售方", "虚构购买方"));

        assertThat(values).containsEntry("receiptNo", "INV-20261219")
                .containsEntry("invoiceDate", "2026-12-19")
                .containsEntry("amount", "1234.56");
        assertThatThrownBy(() -> ReceiptOcrService.normalize(new ReceiptOcrModels.Confirm(
                " ", null, null, null, null, null)))
                .isInstanceOf(ReceiptOcrException.class);
    }

    @Test
    void confirmationRejectsInvalidDatesAndAmounts() {
        assertThatThrownBy(() -> ReceiptOcrService.normalize(new ReceiptOcrModels.Confirm(
                "INV-1", "2026-02-31", null, null, null, null)))
                .isInstanceOf(ReceiptOcrException.class);
        assertThatThrownBy(() -> ReceiptOcrService.normalize(new ReceiptOcrModels.Confirm(
                "INV-1", null, "not-money", null, null, null)))
                .isInstanceOf(ReceiptOcrException.class);
    }
}
