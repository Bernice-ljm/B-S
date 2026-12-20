package edu.zju.approval.receipt.ocr;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
public final class ReceiptOcrModels {
    private ReceiptOcrModels(){}
    public record Confirm(@NotBlank @Size(max=128) String receiptNo,
                          @Size(max=32) String invoiceDate,
                          @Size(max=32) String amount,
                          @Size(max=64) String invoiceCode,
                          @Size(max=200) String sellerName,
                          @Size(max=200) String buyerName){}
    public record View(long id,long attachmentId,String status,Map<String,Object> extractedFields,
                       Map<String,Object> confirmedFields,String errorCode,Instant requestedAt,
                       Instant recognizedAt,Instant confirmedAt){}
}
