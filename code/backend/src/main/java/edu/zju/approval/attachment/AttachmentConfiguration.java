package edu.zju.approval.attachment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

@Configuration
public class AttachmentConfiguration {
    @Bean
    LocalAttachmentStorage localAttachmentStorage(
            @Value("${app.storage.attachment-root}") String root) {
        return new LocalAttachmentStorage(Path.of(root));
    }
}
