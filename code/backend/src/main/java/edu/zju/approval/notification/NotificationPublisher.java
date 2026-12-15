package edu.zju.approval.notification;

public interface NotificationPublisher {
    void taskAssigned(long recipientId, long applicationId, long taskId);

    void applicationEvent(long recipientId, long applicationId, NotificationType type, String idempotencyKey);

    static NotificationPublisher noop() {
        return new NotificationPublisher() {
            @Override public void taskAssigned(long recipientId, long applicationId, long taskId) { }
            @Override public void applicationEvent(long recipientId, long applicationId,
                                                   NotificationType type, String idempotencyKey) { }
        };
    }
}
