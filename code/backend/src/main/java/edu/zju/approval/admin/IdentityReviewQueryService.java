package edu.zju.approval.admin;

import static edu.zju.approval.admin.AdminManagementException.Reason.INVALID_QUERY;

import java.util.ArrayList;
import java.util.List;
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
public class IdentityReviewQueryService {

  private static final List<String> REVIEW_STATUSES = List.of(
    "PENDING",
    "APPROVED",
    "REJECTED"
  );

  private final JdbcTemplate jdbc;
  private final AdminRecordRepository records;
  private final IdentityReviewPolicy reviewPolicy;

  public IdentityReviewQueryService(
    JdbcTemplate jdbc,
    AdminRecordRepository records,
    IdentityReviewPolicy reviewPolicy
  ) {
    this.jdbc = jdbc;
    this.records = records;
    this.reviewPolicy = reviewPolicy;
  }

  @Transactional(readOnly = true)
  public AdminModels.PageView<AdminModels.ReviewView> list(
    long actorId,
    String status,
    Long departmentId,
    String keyword,
    int page,
    int size
  ) {
    validatePage(page, size);
    if (!REVIEW_STATUSES.contains(status)) throw fail(
      "Invalid review status"
    );
    IdentityReviewPolicy.Scope scope = reviewPolicy.scopeFor(actorId);
    String where = " WHERE mr.request_type='DEPARTMENT_JOIN' AND mr.status=?";
    List<Object> args = new ArrayList<>(List.of(status));
    where += scope.sql();
    args.addAll(scope.args());
    if (departmentId != null) {
      where += " AND mr.requested_department_id=?";
      args.add(departmentId);
    }
    if (keyword != null && !keyword.isBlank()) {
      where +=
        " AND (u.username LIKE ? OR u.full_name LIKE ? OR u.email LIKE ?)";
      String query = "%" + keyword.trim() + "%";
      args.add(query);
      args.add(query);
      args.add(query);
    }
    long total = jdbc.queryForObject(
      "SELECT COUNT(*) FROM membership_requests mr JOIN users u ON u.id=mr.user_id" +
        where,
      Long.class,
      args.toArray()
    );
    args.add(size);
    args.add((long) page * size);
    var items = jdbc.query(
      records.reviewSelect() +
        where +
        " ORDER BY mr.created_at DESC,mr.id DESC LIMIT ? OFFSET ?",
      records::mapReview,
      args.toArray()
    );
    return new AdminModels.PageView<>(items, page, size, total);
  }

  @Transactional(readOnly = true)
  public AdminModels.ReviewView get(long actorId, long requestId) {
    var result = records.findReview(requestId, false);
    reviewPolicy.requireAccess(
      reviewPolicy.scopeFor(actorId),
      result.requestedDepartment().id(),
      result.requestedRole().roleKey()
    );
    return result;
  }

  @Transactional(readOnly = true)
  public List<AdminModels.ReviewDepartmentGroup> groups(long actorId) {
    IdentityReviewPolicy.Scope scope = reviewPolicy.scopeFor(actorId);
    List<Object> args = new ArrayList<>(scope.args());
    String sql =
      "SELECT d.id,d.name,COUNT(*) FROM membership_requests mr " +
      "JOIN departments d ON d.id=mr.requested_department_id " +
      "WHERE mr.request_type='DEPARTMENT_JOIN' AND mr.status='PENDING'" +
      scope.sql() +
      " GROUP BY d.id,d.name ORDER BY d.name,d.id";
    var groups = new ArrayList<>(
      jdbc.query(
        sql,
        (rs, rowNumber) ->
          new AdminModels.ReviewDepartmentGroup(
            rs.getLong(1),
            rs.getString(2),
            rs.getLong(3),
            scope.kind() == IdentityReviewPolicy.Kind.ROOT
          ),
        args.toArray()
      )
    );
    return groups;
  }

  private static void validatePage(int page, int size) {
    if (page < 0 || size < 1 || size > 100) throw fail(
      "Invalid page request"
    );
  }

  private static AdminManagementException fail(String message) {
    return new AdminManagementException(INVALID_QUERY, message);
  }
}
