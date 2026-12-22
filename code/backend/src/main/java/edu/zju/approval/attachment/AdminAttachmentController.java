package edu.zju.approval.attachment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/attachments")
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class AdminAttachmentController {
    private final AttachmentService service;
    public AdminAttachmentController(AttachmentService service) {
        this.service = service;
    }

    @PostMapping("/cleanup")
    public CleanupResult cleanup() {
        return new CleanupResult(service.cleanupUnbound());
    }
    public record CleanupResult(int deletedUnboundAttachments) { }
}
