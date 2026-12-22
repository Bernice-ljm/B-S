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
public class WorkflowTemplateQueryService {

    private final JdbcTemplate jdbc;
    private final WorkflowTemplateAuthorization authorization;
    private final WorkflowTemplateViewReader templates;

    public WorkflowTemplateQueryService(
        JdbcTemplate jdbc,
        WorkflowTemplateAuthorization authorization,
        WorkflowTemplateViewReader templates
    ) {
        this.jdbc = jdbc;
        this.authorization = authorization;
        this.templates = templates;
    }

    @Transactional(readOnly = true)
    public AdminModels.PageView<WorkflowTemplateCommandService.TemplateView> list(
        long actorId,
        String status,
        String keyword,
        int page,
        int size
    ) {
        authorization.verifyAdmin(actorId);
        if (
            page < 0 ||
            size < 1 ||
            size > 100 ||
            (status != null &&
                !List.of("DRAFT", "PUBLISHED", "DISABLED").contains(status))
        ) throw new AdminManagementException(
            INVALID_QUERY,
            "Template query is invalid"
        );
        String where = " WHERE 1=1";
        var args = new ArrayList<Object>();
        if (status != null) {
            where += " AND t.status=?";
            args.add(status);
        }
        if (keyword != null && !keyword.isBlank()) {
            where += " AND (t.template_key LIKE ? OR t.name LIKE ?)";
            String query = "%" + keyword.trim() + "%";
            args.add(query);
            args.add(query);
        }
        long total = jdbc.queryForObject(
            "SELECT COUNT(*) FROM workflow_templates t" + where,
            Long.class,
            args.toArray()
        );
        args.add(size);
        args.add((long) page * size);
        var ids = jdbc.queryForList(
            "SELECT t.id FROM workflow_templates t" +
                where +
                " ORDER BY t.updated_at DESC,t.id DESC LIMIT ? OFFSET ?",
            Long.class,
            args.toArray()
        );
        return new AdminModels.PageView<>(
            ids.stream().map(templates::find).toList(),
            page,
            size,
            total
        );
    }

    @Transactional(readOnly = true)
    public WorkflowTemplateCommandService.TemplateView get(
        long actorId,
        long templateId
    ) {
        authorization.verifyAdmin(actorId);
        return templates.find(templateId);
    }

    @Transactional(readOnly = true)
    public List<AdminModels.DepartmentView> departments(long actorId) {
        authorization.verifyAdmin(actorId);
        return jdbc.query(
            "SELECT id,department_code,name,status FROM departments ORDER BY name,id",
            (rs, rowNumber) ->
                new AdminModels.DepartmentView(
                    rs.getLong(1),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getString(4)
                )
        );
    }
}
