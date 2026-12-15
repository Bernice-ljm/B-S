package edu.zju.approval.attachment;

import edu.zju.approval.auth.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.nio.charset.StandardCharsets;

@RestController
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class AttachmentController {
    private final AttachmentService service;
    public AttachmentController(AttachmentService service) { this.service = service; }

    @PostMapping(path = "/api/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    AttachmentView upload(@RequestParam("file") MultipartFile file) {
        return service.upload(CurrentUser.get().orElseThrow(), file);
    }

    @org.springframework.web.bind.annotation.GetMapping("/api/attachments/{attachmentId}/content")
    ResponseEntity<ByteArrayResource> download(@PathVariable long attachmentId) {
        var attachment = service.download(CurrentUser.get().orElseThrow(), attachmentId);
        var disposition = ContentDisposition.attachment()
                .filename(attachment.originalName(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(attachment.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .contentLength(attachment.bytes().length)
                .body(new ByteArrayResource(attachment.bytes()));
    }

    @PostMapping("/api/applications/{applicationId}/attachments")
    AttachmentView bind(@PathVariable long applicationId,
                        @Valid @RequestBody AttachmentBindingRequest request) {
        if (request.fieldId() != null) {
            service.bindField(CurrentUser.get().orElseThrow(), applicationId, request.fieldId(),
                    request.attachmentId(), request.sequenceNo() == null ? 1 : request.sequenceNo());
            return service.listForApplication(applicationId).stream()
                    .filter(item -> item.id() == request.attachmentId()).findFirst().orElseThrow();
        }
        return service.bind(CurrentUser.get().orElseThrow(), applicationId, request);
    }

    @DeleteMapping("/api/applications/{applicationId}/attachments/{attachmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unbind(@PathVariable long applicationId, @PathVariable long attachmentId) {
        service.unbind(CurrentUser.get().orElseThrow(), applicationId, attachmentId);
    }

    @PostMapping("/api/applications/{applicationId}/receipts")
    AttachmentView bindReceipt(@PathVariable long applicationId,
                               @Valid @RequestBody ReceiptBindingRequest request) {
        return service.bindReceipt(CurrentUser.get().orElseThrow(), applicationId, request);
    }

    @DeleteMapping("/api/applications/{applicationId}/receipts/{attachmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unbindReceipt(@PathVariable long applicationId, @PathVariable long attachmentId) {
        service.unbindReceipt(CurrentUser.get().orElseThrow(), applicationId, attachmentId);
    }
}
