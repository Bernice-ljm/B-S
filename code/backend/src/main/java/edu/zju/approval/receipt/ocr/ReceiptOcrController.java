package edu.zju.approval.receipt.ocr;

import edu.zju.approval.auth.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/applications/{applicationId}/receipt-ocr")
@ConditionalOnExpression(
  "${app.persistence.enabled:true} and ${app.ocr.enabled:true}"
)
public class ReceiptOcrController {

  private final ReceiptOcrService service;

  public ReceiptOcrController(ReceiptOcrService service) {
    this.service = service;
  }

  @PostMapping("/attachments/{attachmentId}")
  public ReceiptOcrModels.View request(
    @PathVariable long applicationId,
    @PathVariable long attachmentId
  ) {
    return service.request(user(), applicationId, attachmentId);
  }

  @GetMapping("/{jobId}")
  public ReceiptOcrModels.View get(
    @PathVariable long applicationId,
    @PathVariable long jobId
  ) {
    return service.get(user(), applicationId, jobId);
  }

  @PostMapping("/{jobId}/confirm")
  public ReceiptOcrModels.View confirm(
    @PathVariable long applicationId,
    @PathVariable long jobId,
    @Valid @RequestBody ReceiptOcrModels.Confirm body
  ) {
    return service.confirm(user(), applicationId, jobId, body);
  }

  @PostMapping("/{jobId}/reject")
  public ReceiptOcrModels.View reject(
    @PathVariable long applicationId,
    @PathVariable long jobId
  ) {
    return service.reject(user(), applicationId, jobId);
  }

  private static long user() {
    return CurrentUser.get().orElseThrow().userId();
  }
}
