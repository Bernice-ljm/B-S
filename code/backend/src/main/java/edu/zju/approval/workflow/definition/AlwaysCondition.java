package edu.zju.approval.workflow.definition;

public record AlwaysCondition() implements ConditionRuleSource {
    public static final AlwaysCondition INSTANCE = new AlwaysCondition();
}
