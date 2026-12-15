package edu.zju.approval.workflow.action;

import edu.zju.approval.workflow.write.HandledWorkflowTask;

import java.util.List;

public record HandledTaskPage(List<HandledWorkflowTask> items, long total, int page, int size) {
    public HandledTaskPage { items = List.copyOf(items); }
}
