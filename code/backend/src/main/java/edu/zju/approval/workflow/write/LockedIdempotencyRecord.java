package edu.zju.approval.workflow.write;

import edu.zju.approval.workflow.runtime.IdempotencyStatus;

import java.time.LocalDateTime;

public record LockedIdempotencyRecord(long id, long actorId, String operation,
                                      String idempotencyKey, long resourceId,
                                      Integer draftVersion, String requestHash,
                                      IdempotencyStatus status, String savedResult,
                                      LocalDateTime createdAt, LocalDateTime completedAt) { }
