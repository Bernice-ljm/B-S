package edu.zju.approval.workflow.action;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActOnTaskCommandTests {
    @Test
    void normalizesCommentsAndAllowsApprovalWithoutOne() {
        assertThat(new ActOnTaskCommand(1, TaskAction.APPROVE, "  reviewed  ", " key ").comment())
                .isEqualTo("reviewed");
        assertThat(new ActOnTaskCommand(1, TaskAction.APPROVE, "  ", "key").comment()).isNull();
    }

    @Test
    void requiresARejectionCommentAndValidIdempotencyKey() {
        assertThatThrownBy(() -> new ActOnTaskCommand(1, TaskAction.REJECT, "  ", "key"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("rejection comment");
        assertThatThrownBy(() -> new ActOnTaskCommand(1, TaskAction.APPROVE, null, " "))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("idempotency key");
    }
}
