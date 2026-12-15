package edu.zju.approval.notification;

import java.util.List;

public record NotificationPage(List<NotificationView> items, int page, int size, long total) {
    public NotificationPage {
        items = List.copyOf(items);
    }
}
