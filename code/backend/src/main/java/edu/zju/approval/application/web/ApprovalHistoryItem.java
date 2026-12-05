package edu.zju.approval.application.web;

import java.time.LocalDateTime;

public record ApprovalHistoryItem(long id, String action, String actorName, String nodeName,
                                  String opinion, String resultStatus, LocalDateTime createdAt) { }
