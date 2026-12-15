package edu.zju.approval.workflow.action;

import edu.zju.approval.auth.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/workflow/tasks")
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class WorkflowTaskController {
    private final WorkflowTaskActionService service;

    public WorkflowTaskController(WorkflowTaskActionService service) {
        this.service = service;
    }

    @GetMapping("/pending")
    PendingTaskPage pending(@RequestParam(defaultValue = "0") int page,
                            @RequestParam(defaultValue = "20") int size,
                            @RequestParam(required = false) String applicationType,
                            @RequestParam(required = false) String applicant,
                            @RequestParam(required = false) String keyword,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo) {
        return service.pending(CurrentUser.get().orElseThrow().userId(), page, size,
                applicationType, applicant, keyword, createdFrom, createdTo);
    }

    @GetMapping("/completed")
    HandledTaskPage completed(@RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "20") int size,
                              @RequestParam(required = false) String applicationType,
                              @RequestParam(required = false) String result,
                              @RequestParam(required = false) String keyword,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate actedFrom,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate actedTo) {
        return service.completed(CurrentUser.get().orElseThrow().userId(), page, size,
                applicationType, result, keyword, actedFrom, actedTo);
    }

    @PostMapping("/{taskId}/actions")
    ActOnTaskResult act(@PathVariable long taskId, @Valid @RequestBody ActOnTaskRequest request) {
        return service.act(CurrentUser.get().orElseThrow().userId(),
                new ActOnTaskCommand(taskId, request.action(), request.comment(), request.idempotencyKey()));
    }
}
