package edu.zju.approval.application.web;

import edu.zju.approval.auth.CurrentUser;
import edu.zju.approval.workflow.submission.SubmitApplicationResult;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.List;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;

@RestController
@RequestMapping("/api/applications")
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class ApplicationController {
    private final ApplicationPortalService service;
    private final ApplicationLifecycleService lifecycle;
    public ApplicationController(ApplicationPortalService service, ApplicationLifecycleService lifecycle) {
        this.service = service;
        this.lifecycle = lifecycle;
    }

    @PostMapping("/procurement")
    @ResponseStatus(HttpStatus.CREATED)
    CreatedApplication createProcurement(@Valid @RequestBody CreateProcurementRequest request) {
        return service.createProcurement(CurrentUser.get().orElseThrow(), request);
    }
    @PostMapping("/custom")
    @ResponseStatus(HttpStatus.CREATED)
    CreatedApplication createCustom(@Valid @RequestBody CreateCustomApplicationRequest request) {
        return service.createCustom(CurrentUser.get().orElseThrow(), request);
    }
    @PostMapping("/travel")
    @ResponseStatus(HttpStatus.CREATED)
    CreatedApplication createTravel(@Valid @RequestBody CreateTravelRequest request) {
        return service.createTravel(CurrentUser.get().orElseThrow(), request);
    }
    @PostMapping("/reimbursement")
    @ResponseStatus(HttpStatus.CREATED)
    CreatedApplication createReimbursement(@Valid @RequestBody CreateReimbursementRequest request) {
        return service.createReimbursement(CurrentUser.get().orElseThrow(), request);
    }
    @PostMapping("/{applicationId}/submit")
    SubmitApplicationResult submit(@PathVariable long applicationId,
                                   @Valid @RequestBody SubmitApplicationRequest request) {
        return service.submit(CurrentUser.get().orElseThrow(), applicationId, request);
    }
    @GetMapping("/mine")
    ApplicationPage mine(@RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "20") int size,
                         @RequestParam(required = false) String status,
                         @RequestParam(required = false) String applicationType,
                         @RequestParam(required = false) String keyword,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate submittedFrom,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate submittedTo) {
        return service.mine(CurrentUser.get().orElseThrow(), page, size, status,
                applicationType, keyword, submittedFrom, submittedTo);
    }
    @GetMapping("/completed")
    ApplicationPage completed(@RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "20") int size,
                              @RequestParam(required = false) String status,
                              @RequestParam(required = false) String applicationType,
                              @RequestParam(required = false) String keyword) {
        return service.completed(CurrentUser.get().orElseThrow(), page, size, status,
                applicationType, keyword);
    }
    @GetMapping("/{applicationId}")
    ApplicationDetails details(@PathVariable long applicationId) {
        return service.details(CurrentUser.get().orElseThrow(), applicationId);
    }
    @GetMapping("/templates/published")
    List<PublishedTemplateView> templates() {
        return service.templates(CurrentUser.get().orElseThrow());
    }

    @GetMapping("/travel-companion-options")
    List<TravelCompanionOption> travelCompanionOptions(@RequestParam(required = false) String keyword) {
        return service.travelCompanionOptions(CurrentUser.get().orElseThrow(), keyword);
    }

    @GetMapping("/reimbursement-sources")
    List<ReimbursementSourceOption> reimbursementSources() {
        return service.reimbursementSources(CurrentUser.get().orElseThrow());
    }

    @PutMapping("/{applicationId}/procurement")
    CreatedApplication updateProcurement(@PathVariable long applicationId,
                                         @RequestParam int expectedDraftVersion,
                                         @Valid @RequestBody CreateProcurementRequest request) {
        return lifecycle.updateProcurement(CurrentUser.get().orElseThrow(), applicationId,
                expectedDraftVersion, request);
    }

    @PutMapping("/{applicationId}/custom")
    CreatedApplication updateCustom(@PathVariable long applicationId,
                                    @RequestParam int expectedDraftVersion,
                                    @Valid @RequestBody CreateCustomApplicationRequest request) {
        return lifecycle.updateCustom(CurrentUser.get().orElseThrow(), applicationId,
                expectedDraftVersion, request);
    }

    @PutMapping("/{applicationId}/travel")
    CreatedApplication updateTravel(@PathVariable long applicationId,
                                    @RequestParam int expectedDraftVersion,
                                    @Valid @RequestBody CreateTravelRequest request) {
        return lifecycle.updateTravel(CurrentUser.get().orElseThrow(), applicationId,
                expectedDraftVersion, request);
    }

    @PutMapping("/{applicationId}/reimbursement")
    CreatedApplication updateReimbursement(@PathVariable long applicationId,
                                           @RequestParam int expectedDraftVersion,
                                           @Valid @RequestBody CreateReimbursementRequest request) {
        return lifecycle.updateReimbursement(CurrentUser.get().orElseThrow(), applicationId,
                expectedDraftVersion, request);
    }

    @DeleteMapping("/{applicationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteDraft(@PathVariable long applicationId, @RequestParam int expectedDraftVersion) {
        lifecycle.deleteDraft(CurrentUser.get().orElseThrow(), applicationId, expectedDraftVersion);
    }

    @PostMapping("/{applicationId}/withdraw")
    WithdrawApplicationResult withdraw(@PathVariable long applicationId,
                                       @Valid @RequestBody WithdrawApplicationRequest request) {
        return lifecycle.withdraw(CurrentUser.get().orElseThrow(), applicationId, request);
    }

    @PostMapping("/{applicationId}/copies")
    @ResponseStatus(HttpStatus.CREATED)
    CreatedApplication copy(@PathVariable long applicationId) {
        return lifecycle.copyToDraft(CurrentUser.get().orElseThrow(), applicationId);
    }
}
