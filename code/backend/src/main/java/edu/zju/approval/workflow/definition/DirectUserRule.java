package edu.zju.approval.workflow.definition;

public record DirectUserRule(long userId) implements ApproverRuleDefinition {
    public static final String RESERVED_DUTY_KEY = "DIRECT_USER";

    public DirectUserRule {
        if (userId <= 0) {
            throw new IllegalArgumentException("direct user id must be positive");
        }
    }
}
