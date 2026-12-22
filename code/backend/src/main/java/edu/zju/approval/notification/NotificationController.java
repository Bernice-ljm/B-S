package edu.zju.approval.notification;

import edu.zju.approval.auth.CurrentUser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class NotificationController {
    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    public NotificationPage list(@RequestParam(required = false) Boolean unread,
                                 @RequestParam(required = false) String type,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "20") int size) {
        return service.list(CurrentUser.get().orElseThrow(), unread, type, page, size);
    }

    @GetMapping("/unread-count")
    public UnreadCount unreadCount() {
        return new UnreadCount(service.unreadCount(CurrentUser.get().orElseThrow()));
    }

    @PostMapping("/{notificationId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@PathVariable long notificationId) {
        if (!service.markRead(CurrentUser.get().orElseThrow(), notificationId)) {
            throw NotificationException.notFound();
        }
    }

    @PostMapping("/read-all")
    public ReadAllResult markAllRead() {
        return new ReadAllResult(service.markAllRead(CurrentUser.get().orElseThrow()));
    }

    public record UnreadCount(long count) { }
    public record ReadAllResult(int updated) { }
}
