package edu.zju.approval.attachment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.nio.file.Path;

@Configuration
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class AttachmentConfiguration {
    @Bean
    LocalAttachmentStorage localAttachmentStorage(
            @Value("${app.storage.attachment-root}") String root) {
        return new LocalAttachmentStorage(Path.of(root));
    }
}
