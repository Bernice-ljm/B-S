package edu.zju.approval.admin;

import java.util.Map;

public class AdminManagementException extends RuntimeException {
    private final Reason reason;
    private final Map<String, Object> details;

    public AdminManagementException(Reason reason, String message) {
        this(reason, message, Map.of());
    }

    public AdminManagementException(Reason reason, String message, Map<String, Object> details) {
        super(message);
        this.reason = reason;
        this.details = Map.copyOf(details);
    }

    public Reason reason() { return reason; }
    public Map<String, Object> details() { return details; }

    public enum Reason {
        INVALID_QUERY, IDENTITY_REVIEW_NOT_FOUND, USER_NOT_FOUND, ROLE_NOT_FOUND,
        DEPARTMENT_NOT_FOUND, DEPARTMENT_CODE_CONFLICT, DEPARTMENT_HIERARCHY_CONFLICT,
        DEPARTMENT_STATE_CONFLICT, DEPARTMENT_IN_USE,
        IDENTITY_REVIEW_ACCESS_DENIED, ROOT_ADMIN_PROTECTED, SYSTEM_ADMIN_GOVERNANCE_REQUIRED,
        SELF_IDENTITY_REVIEW_FORBIDDEN, SELF_ACCOUNT_STATE_CHANGE_FORBIDDEN, SELF_ROLE_CHANGE_FORBIDDEN,
        DEPARTMENT_UNAVAILABLE, IDENTITY_REVIEW_ALREADY_PROCESSED, IDENTITY_REVIEW_STATE_CONFLICT,
        AUTHORIZATION_VERSION_EXHAUSTED, IDEMPOTENCY_CONFLICT, IDEMPOTENCY_IN_PROGRESS,
        USER_STATE_CONFLICT, LAST_ACTIVE_ADMIN_REQUIRED, FORMAL_DEPARTMENT_UNAVAILABLE,
        BASE_ROLE_REQUIRED, ROLE_UNAVAILABLE, ROLE_ALREADY_GRANTED, ROLE_NOT_GRANTED,
        TARGET_USER_NOT_ACTIVE, REAPPLICATION_NOT_ALLOWED, MEMBERSHIP_REQUEST_PENDING,
        PERSISTENCE_CONFLICT, WORKFLOW_TEMPLATE_NOT_FOUND, WORKFLOW_TEMPLATE_VERSION_NOT_FOUND,
        WORKFLOW_TEMPLATE_INVALID, WORKFLOW_TEMPLATE_STATE_CONFLICT, WORKFLOW_TEMPLATE_VERSION_CONFLICT
    }
}
