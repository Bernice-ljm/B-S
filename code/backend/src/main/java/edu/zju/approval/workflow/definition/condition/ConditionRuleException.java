package edu.zju.approval.workflow.definition.condition;

public class ConditionRuleException extends RuntimeException {
    public enum Reason {
        JSON_FORMAT,
        SCHEMA_VERSION,
        AST_STRUCTURE,
        UNKNOWN_FIELD,
        UNSUPPORTED_FIELD_TYPE,
        INVALID_OPERATOR,
        TYPE_CONVERSION,
        MISSING_CONTEXT,
        INVALID_CONTEXT,
        COMPLEXITY_LIMIT
    }

    private final Reason reason;

    public ConditionRuleException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public ConditionRuleException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
