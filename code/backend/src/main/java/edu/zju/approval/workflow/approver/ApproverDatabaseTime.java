package edu.zju.approval.workflow.approver;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Objects;

/** Converts absolute resolution times to the local DATETIME convention used by MySQL. */
final class ApproverDatabaseTime {
    static final ZoneId DATABASE_ZONE = ZoneId.of("Asia/Shanghai");

    private ApproverDatabaseTime() {
    }

    static LocalDateTime fromInstant(Instant instant) {
        return LocalDateTime.ofInstant(Objects.requireNonNull(instant, "instant"), DATABASE_ZONE);
    }
}
