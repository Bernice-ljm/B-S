package edu.zju.approval.application.warning;

import edu.zju.approval.application.domain.ApplicationStatus;

import java.time.LocalDateTime;

public record DuplicateReceiptCandidateRow(long candidateApplicationId,
                                           ApplicationStatus status,
                                           LocalDateTime submittedAt,
                                           String receiptNo,
                                           String sha256) { }
