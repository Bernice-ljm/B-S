package edu.zju.approval.workflow.write;

public record WorkflowTaskRelation(long applicationId, long instanceId, long nodeId, long taskId) { }
