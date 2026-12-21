package edu.zju.approval.receipt.ocr;

public final class ReceiptOcrException extends RuntimeException {

  public enum Reason {
    INVALID_REQUEST,
    ACCESS_DENIED,
    NOT_FOUND,
    STATE_CONFLICT,
    ENGINE_UNAVAILABLE,
  }

  private final Reason reason;

  public ReceiptOcrException(Reason reason, String message) {
    super(message);
    this.reason = reason;
  }

  public ReceiptOcrException(Reason reason, String message, Throwable cause) {
    super(message, cause);
    this.reason = reason;
  }

  public Reason reason() {
    return reason;
  }
}
