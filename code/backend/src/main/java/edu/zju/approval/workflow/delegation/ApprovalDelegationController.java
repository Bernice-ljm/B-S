package edu.zju.approval.workflow.delegation;

import edu.zju.approval.auth.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/workflow/delegations")
@ConditionalOnProperty(
  name = "app.persistence.enabled",
  havingValue = "true",
  matchIfMissing = true
)
public class ApprovalDelegationController {

  private final ApprovalDelegationService service;

  public ApprovalDelegationController(ApprovalDelegationService service) {
    this.service = service;
  }

  @GetMapping
  public List<DelegationModels.View> list() {
    return service.list(user());
  }

  @GetMapping("/candidates")
  public List<DelegationModels.Candidate> candidates() {
    return service.candidates(user());
  }

  @PostMapping
  public DelegationModels.View create(
    @Valid @RequestBody DelegationModels.Create command
  ) {
    return service.create(user(), command);
  }

  @PostMapping("/{id}/revoke")
  public DelegationModels.View revoke(
    @PathVariable long id,
    @Valid @RequestBody DelegationModels.Revoke command
  ) {
    return service.revoke(user(), id, command.reason());
  }

  private static long user() {
    return CurrentUser.get().orElseThrow().userId();
  }
}
