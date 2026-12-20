package edu.zju.approval.notification;

public interface NotificationPublisher {
    void taskAssigned(long recipientId, long applicationId, long taskId);

    void applicationEvent(long recipientId, long applicationId, NotificationType type, String idempotencyKey);

    void delegationEvent(long recipientId, long delegationId, NotificationType type);

    void taskDelegated(long recipientId, long applicationId, long taskId, long delegationId);

    static NotificationPublisher noop() {
        return new NotificationPublisher() {
            @Override public void taskAssigned(long recipientId, long applicationId, long taskId) { }
            @Override public void applicationEvent(long recipientId, long applicationId,
                                                   NotificationType type, String idempotencyKey) { }
            @Override public void delegationEvent(long recipientId, long delegationId, NotificationType type) { }
            @Override public void taskDelegated(long recipientId, long applicationId,
                                                long taskId, long delegationId) { }
        };
    }
}
