package edu.zju.approval.workflow.definition;

import java.util.LinkedHashSet;
import java.util.List;

/** Explicit, ordered approver set used by ALL and ANY_ONE workflow nodes. */
public record DirectUsersRule(List<Long> userIds) implements ApproverRuleDefinition {
    public static final String RESERVED_DUTY_KEY = "DIRECT_USERS";

    public DirectUsersRule {
        if (userIds == null) {
            throw new IllegalArgumentException("direct user ids are required");
        }
        var unique = new LinkedHashSet<Long>();
        for (Long userId : userIds) {
            if (userId == null || userId <= 0) {
                throw new IllegalArgumentException("direct user ids must be positive");
            }
            if (!unique.add(userId)) {
                throw new IllegalArgumentException("direct user ids must be unique");
            }
        }
        if (unique.size() < 2) {
            throw new IllegalArgumentException("DIRECT_USERS requires at least two users");
        }
        userIds = List.copyOf(unique);
    }
}
