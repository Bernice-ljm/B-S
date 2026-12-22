package edu.zju.approval.notification;

import edu.zju.approval.auth.AuthenticatedUser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;

@Service
@ConditionalOnProperty(name = "app.persistence.enabled", havingValue = "true", matchIfMissing = true)
public class NotificationService {
    private final JdbcTemplate jdbc;

    public NotificationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public NotificationPage list(AuthenticatedUser actor, Boolean unread, String type, int page, int size) {
        requireActor(actor);
        if (page < 0 || size < 1 || size > 100) {
            throw NotificationException.invalid("notification page is invalid");
        }
        NotificationType parsed = null;
        if (type != null && !type.isBlank()) {
            try {
                parsed = NotificationType.valueOf(type);
            } catch (IllegalArgumentException ex) {
                throw NotificationException.invalid("notification type is invalid");
            }
        }
        var where = new StringBuilder(" WHERE n.recipient_id=?");
        var args = new ArrayList<Object>();
        args.add(actor.userId());
        if (unread != null) {
            where.append(unread ? " AND n.read_at IS NULL" : " AND n.read_at IS NOT NULL");
        }
        if (parsed != null) {
            where.append(" AND n.notification_type=?");
            args.add(parsed.name());
        }
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM notifications n" + where, Long.class, args.toArray());
        args.add(size);
        args.add(Math.multiplyExact((long) page, size));
        var items = jdbc.query("SELECT n.id,n.notification_type,n.application_id,n.delegation_id,a.application_no,a.title,"
                        + "n.created_at,n.read_at FROM notifications n LEFT JOIN applications a ON a.id=n.application_id"
                        + where + " ORDER BY n.created_at DESC,n.id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new NotificationView(rs.getLong("id"),
                        NotificationType.valueOf(rs.getString("notification_type")),
                        nullableLong(rs, "application_id"), nullableLong(rs, "delegation_id"),
                        rs.getString("application_no"), rs.getString("title"),
                        rs.getTimestamp("created_at").toLocalDateTime(),
                        rs.getTimestamp("read_at") == null ? null : rs.getTimestamp("read_at").toLocalDateTime()),
                args.toArray());
        return new NotificationPage(items, page, size, total);
    }

    @Transactional(readOnly = true)
    public long unreadCount(AuthenticatedUser actor) {
        requireActor(actor);
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND read_at IS NULL",
                Long.class, actor.userId());
        return count == null ? 0 : count;
    }

    @Transactional
    public boolean markRead(AuthenticatedUser actor, long notificationId) {
        requireActor(actor);
        return jdbc.update("UPDATE notifications SET read_at=CURRENT_TIMESTAMP(3) "
                        + "WHERE id=? AND recipient_id=? AND read_at IS NULL", notificationId, actor.userId()) == 1
                || jdbc.query("SELECT id FROM notifications WHERE id=? AND recipient_id=? AND read_at IS NOT NULL",
                (rs, row) -> rs.getLong(1), notificationId, actor.userId()).size() == 1;
    }

    @Transactional
    public int markAllRead(AuthenticatedUser actor) {
        requireActor(actor);
        return jdbc.update("UPDATE notifications SET read_at=CURRENT_TIMESTAMP(3) "
                + "WHERE recipient_id=? AND read_at IS NULL", actor.userId());
    }

    private static void requireActor(AuthenticatedUser actor) {
        if (actor == null || actor.userId() <= 0) {
            throw new IllegalArgumentException("authenticated user is required");
        }
    }

    private static Long nullableLong(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
