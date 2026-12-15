package edu.zju.approval.notification;

import edu.zju.approval.auth.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationServiceTests {
    private final AuthenticatedUser user = new AuthenticatedUser(7,"user","User",3L, Set.of("EMPLOYEE"),"ACTIVE");

    @Test
    void unreadCountIsAlwaysScopedToCurrentUser() {
        var jdbc=mock(JdbcTemplate.class); when(jdbc.queryForObject(anyString(),eq(Long.class),eq(7L))).thenReturn(4L);
        assertThat(new NotificationService(jdbc).unreadCount(user)).isEqualTo(4);
        verify(jdbc).queryForObject(contains("recipient_id=?"),eq(Long.class),eq(7L));
    }

    @Test
    void anotherUsersNotificationCannotBeMarkedRead() {
        var jdbc=mock(JdbcTemplate.class); when(jdbc.update(anyString(),eq(91L),eq(7L))).thenReturn(0);
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), eq(91L), eq(7L)))
                .thenReturn(List.of());
        assertThat(new NotificationService(jdbc).markRead(user,91)).isFalse();
        verify(jdbc).update(contains("recipient_id=?"),eq(91L),eq(7L));
    }

    @Test
    void bulkReadOnlyUpdatesCurrentUsersUnreadRows() {
        var jdbc=mock(JdbcTemplate.class); when(jdbc.update(anyString(),eq(7L))).thenReturn(3);
        assertThat(new NotificationService(jdbc).markAllRead(user)).isEqualTo(3);
        verify(jdbc).update(argThat(sql -> sql.contains("recipient_id=?") && sql.contains("read_at IS NULL")),eq(7L));
    }

    @Test
    void taskEventKeyMakesRetriesIdempotentAtDatabaseBoundary() {
        var jdbc=mock(JdbcTemplate.class); var writer=new InAppNotificationWriter(jdbc);
        writer.taskAssigned(31,10,501); writer.taskAssigned(31,10,501);
        verify(jdbc,times(2)).update(contains("ON DUPLICATE KEY UPDATE"),eq(31L),eq("TASK:501"),
                eq("TASK_ASSIGNED"),eq(10L));
    }

    @Test
    void notificationWriteFailureIsNotSwallowed() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.update(anyString(),anyLong(),anyString(),anyString(),anyLong()))
                .thenThrow(new DataIntegrityViolationException("write failed"));
        assertThatThrownBy(() -> new InAppNotificationWriter(jdbc).taskAssigned(31,10,501))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
