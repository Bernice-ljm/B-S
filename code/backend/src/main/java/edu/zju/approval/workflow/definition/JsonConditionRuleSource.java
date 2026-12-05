package edu.zju.approval.workflow.definition;

public record JsonConditionRuleSource(String rawJson) implements ConditionRuleSource {
    public JsonConditionRuleSource {
        if (rawJson == null || rawJson.isBlank() || rawJson.length() > 65_535) {
            throw new IllegalArgumentException("condition JSON must contain 1..65535 characters");
        }
    }
}
