package edu.zju.approval.workflow.write;

public final class WorkflowWriteConflictException extends IllegalStateException {
    public WorkflowWriteConflictException(String operation) {
        super("Workflow write state conflict during " + operation);
    }
}
