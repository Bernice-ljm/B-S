package edu.zju.approval.admin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

final class AdminAuditRepository {

    private static final String AUDIT_SELECT =
        "SELECT id,operation_id,actor_kind,actor_id,actor_label,action," +
        "target_type,target_id,before_summary,after_summary,reason," +
        "request_key,created_at FROM admin_audit_logs";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    AdminAuditRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    AdminModels.PageView<AdminModels.AuditView> findPage(
        String operationId,
        String targetType,
        Long targetId,
        String action,
        Long actorId,
        int page,
        int size
    ) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        addTextFilter(where, args, "operation_id", operationId);
        addTextFilter(where, args, "target_type", targetType);
        if (targetId != null) {
            where.append(" AND target_id=?");
            args.add(targetId);
        }
        addTextFilter(where, args, "action", action);
        if (actorId != null) {
            where.append(" AND actor_id=?");
            args.add(actorId);
        }

        long total = jdbc.queryForObject(
            "SELECT COUNT(*) FROM admin_audit_logs" + where,
            Long.class,
            args.toArray()
        );
        args.add(size);
        args.add((long) page * size);
        var items = jdbc.query(
            AUDIT_SELECT +
                where +
                " ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",
            (rs, row) ->
                new AdminModels.AuditView(
                    rs.getLong(1),
                    rs.getString(2),
                    rs.getString(3),
                    (Long) rs.getObject(4),
                    rs.getString(5),
                    rs.getString(6),
                    rs.getString(7),
                    rs.getLong(8),
                    jsonMap(rs.getString(9)),
                    jsonMap(rs.getString(10)),
                    rs.getString(11),
                    rs.getString(12),
                    rs.getObject(13, LocalDateTime.class)
                ),
            args.toArray()
        );
        return new AdminModels.PageView<>(items, page, size, total);
    }

    private static void addTextFilter(
        StringBuilder where,
        List<Object> args,
        String column,
        String value
    ) {
        if (value == null || value.isBlank()) return;
        where.append(" AND ").append(column).append("=?");
        args.add(value);
    }

    private Map<String, Object> jsonMap(String value) {
        if (value == null) return Map.of();
        try {
            return json.readValue(value, new TypeReference<>() {});
        } catch (JacksonException exception) {
            return Map.of();
        }
    }
}
