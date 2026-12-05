package edu.zju.approval.application.web;

public record CustomFieldRow(long fieldId, String fieldKey, String label, String dataType,
                             boolean required, int sequenceNo, String valueText) { }
