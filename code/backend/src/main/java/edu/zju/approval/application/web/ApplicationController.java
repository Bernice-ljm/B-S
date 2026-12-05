package edu.zju.approval.application.web;

import edu.zju.approval.auth.CurrentUser;
import edu.zju.approval.workflow.submission.SubmitApplicationResult;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/applications")
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class ApplicationController {
    private final ApplicationPortalService service;
    public ApplicationController(ApplicationPortalService service) { this.service = service; }

    @PostMapping("/procurement")
    CreatedApplication createProcurement(@Valid @RequestBody CreateProcurementRequest request) {
        return service.createProcurement(CurrentUser.get().orElseThrow(), request);
    }
    @PostMapping("/custom")
    CreatedApplication createCustom(@Valid @RequestBody CreateCustomApplicationRequest request) {
        return service.createCustom(CurrentUser.get().orElseThrow(), request);
    }
    @PostMapping("/{applicationId}/submit")
    SubmitApplicationResult submit(@PathVariable long applicationId,
                                   @Valid @RequestBody SubmitApplicationRequest request) {
        return service.submit(CurrentUser.get().orElseThrow(), applicationId, request);
    }
    @GetMapping("/mine")
    ApplicationPage mine(@RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "20") int size) {
        return service.mine(CurrentUser.get().orElseThrow(), page, size);
    }
    @GetMapping("/{applicationId}")
    ApplicationDetails details(@PathVariable long applicationId) {
        return service.details(CurrentUser.get().orElseThrow(), applicationId);
    }
    @GetMapping("/templates/published")
    List<PublishedTemplateView> templates() {
        return service.templates(CurrentUser.get().orElseThrow());
    }
}
