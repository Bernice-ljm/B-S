package edu.zju.approval.workflow.action;

import edu.zju.approval.workflow.write.PendingWorkflowTask;

import java.util.List;

public record PendingTaskPage(List<PendingWorkflowTask> items, long total, int page, int size) {
    public PendingTaskPage {
        items = List.copyOf(items);
    }
}
