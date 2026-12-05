package edu.zju.approval.application.draft;

public sealed interface DraftContent
        permits ProcurementDraft, TravelDraft, ReimbursementDraft, CustomApplicationDraft {
}
