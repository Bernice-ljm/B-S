package edu.zju.approval.admin;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.admin-bootstrap.enabled", havingValue = "true")
public class AdminBootstrapRunner implements ApplicationRunner {
    private final AdminBootstrapService service;
    private final String username;
    private final String reason;

    public AdminBootstrapRunner(AdminBootstrapService service,
                                @Value("${app.admin-bootstrap.target-username:}") String username,
                                @Value("${app.admin-bootstrap.reason:}") String reason) {
        this.service = service; this.username = username; this.reason = reason;
    }

    @Override public void run(ApplicationArguments args) {
        if (username.isBlank() || reason.isBlank())
            throw new IllegalStateException("Bootstrap target username and reason are required");
        String actor = System.getProperty("user.name", "unknown-os-user").trim();
        if (actor.isBlank()) throw new IllegalStateException("Trusted OS actor is unavailable");
        service.bootstrap(username.trim(), reason.trim(), "OS:" + actor);
    }
}
