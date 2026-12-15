package edu.zju.approval.notification;

import java.time.LocalDateTime;

public record NotificationView(long id, NotificationType notificationType,
                               long applicationId, String applicationNo, String applicationTitle,
                               LocalDateTime createdAt, LocalDateTime readAt) { }
