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
                            @RequestParam(defaultValue = "20") int size) {
        return service.pending(CurrentUser.get().orElseThrow().userId(), page, size);
    }

    @PostMapping("/{taskId}/actions")
    ActOnTaskResult act(@PathVariable long taskId, @Valid @RequestBody ActOnTaskRequest request) {
        return service.act(CurrentUser.get().orElseThrow().userId(),
                new ActOnTaskCommand(taskId, request.action(), request.comment(), request.idempotencyKey()));
    }
}
