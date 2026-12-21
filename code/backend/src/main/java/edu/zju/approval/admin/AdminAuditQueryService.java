package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.INVALID_QUERY;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(
  name = "app.persistence.enabled",
  havingValue = "true",
  matchIfMissing = true
)
public class AdminAuditQueryService {

  private final AdminAuditRepository audits;

  public AdminAuditQueryService(JdbcTemplate jdbc, ObjectMapper json) {
    this.audits = new AdminAuditRepository(jdbc, json);
  }

  @Transactional(readOnly = true)
  public AdminModels.PageView<AdminModels.AuditView> list(
    String operationId,
    String targetType,
    Long targetId,
    String action,
    Long actorId,
    int page,
    int size
  ) {
    if (page < 0 || size < 1 || size > 100) throw new AdminManagementException(
      INVALID_QUERY,
      "Invalid page request"
    );
    return audits.findPage(
      operationId,
      targetType,
      targetId,
      action,
      actorId,
      page,
      size
    );
  }
}
