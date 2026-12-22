package edu.zju.approval.auth;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/auth/me/avatar")
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class UserAvatarController {
    private final UserAvatarService service;

    public UserAvatarController(UserAvatarService service) {
        this.service = service;
    }

    @GetMapping
    ResponseEntity<ByteArrayResource> content() {
        long userId = CurrentUser.get().orElseThrow().userId();
        var avatar = service.find(userId).orElseThrow(() ->
                new UserAvatarException(UserAvatarException.Reason.NOT_FOUND, "Avatar not found"));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(avatar.mimeType()))
                .contentLength(avatar.bytes().length)
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(new ByteArrayResource(avatar.bytes()));
    }

    @PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Map<String, Long> update(@RequestParam("file") MultipartFile file) {
        long userId = CurrentUser.get().orElseThrow().userId();
        return Map.of("avatarVersion", service.store(userId, file).version());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete() {
        service.delete(CurrentUser.get().orElseThrow().userId());
    }
}
