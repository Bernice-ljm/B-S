package edu.zju.approval.workflow.submission;

public final class SubmissionValidationException extends RuntimeException {
    private final String ruleCode;

    public SubmissionValidationException(String ruleCode, String message) {
        super(message);
        if (ruleCode == null || ruleCode.isBlank()) throw new IllegalArgumentException("rule code is required");
        this.ruleCode = ruleCode;
    }

    public String ruleCode() { return ruleCode; }
}
