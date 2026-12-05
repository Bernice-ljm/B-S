package edu.zju.approval.application.web;

import java.util.List;

public record ApplicationPage(List<ApplicationSummary> items, long total, int page, int size) {
    public ApplicationPage { items = List.copyOf(items); }
}
