package edu.zju.approval.workflow.definition;

public sealed interface ConditionRuleSource permits AlwaysCondition, JsonConditionRuleSource {
}
