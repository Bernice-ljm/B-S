package edu.zju.approval.web;

import edu.zju.approval.application.web.ApplicationPortalException;
import edu.zju.approval.workflow.action.WorkflowTaskActionException;
import edu.zju.approval.workflow.submission.SubmissionValidationException;
import edu.zju.approval.workflow.submission.WorkflowSubmissionException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.converter.HttpMessageNotReadableException;
import edu.zju.approval.user.UserIdentityException;
import edu.zju.approval.auth.UserAvatarException;
import edu.zju.approval.admin.AdminManagementException;
import edu.zju.approval.attachment.AttachmentException;
import edu.zju.approval.notification.NotificationException;
import edu.zju.approval.statistics.DepartmentStatisticsException;
import edu.zju.approval.workflow.delegation.DelegationException;
import edu.zju.approval.receipt.ocr.ReceiptOcrException;
import org.springframework.dao.DataAccessException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ReceiptOcrException.class)
    ResponseEntity<ApiError> handleOcr(ReceiptOcrException exception, HttpServletRequest request) {
        HttpStatus status = switch (exception.reason()) {
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID_REQUEST -> HttpStatus.UNPROCESSABLE_ENTITY;
            case STATE_CONFLICT -> HttpStatus.CONFLICT;
            case ENGINE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).body(new ApiError("RECEIPT_OCR_" + exception.reason().name(),
                exception.getMessage(), request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(DelegationException.class)
    ResponseEntity<ApiError> handleDelegation(DelegationException exception, HttpServletRequest request) {
        HttpStatus status = switch (exception.reason()) {
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID_REQUEST -> HttpStatus.UNPROCESSABLE_ENTITY;
            case CONFLICT -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(new ApiError("DELEGATION_" + exception.reason().name(),
                exception.getMessage(), request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(DepartmentStatisticsException.class)
    ResponseEntity<ApiError> handleDepartmentStatistics(
            DepartmentStatisticsException exception, HttpServletRequest request) {
        HttpStatus status = exception.reason() == DepartmentStatisticsException.Reason.ACCESS_DENIED
                ? HttpStatus.FORBIDDEN : HttpStatus.UNPROCESSABLE_ENTITY;
        return ResponseEntity.status(status).body(new ApiError(
                "DEPARTMENT_STATISTICS_" + exception.reason().name(), exception.getMessage(),
                request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(NotificationException.class)
    ResponseEntity<ApiError> handleNotification(NotificationException exception, HttpServletRequest request) {
        HttpStatus status = exception.reason() == NotificationException.Reason.NOT_FOUND
                ? HttpStatus.NOT_FOUND : HttpStatus.UNPROCESSABLE_ENTITY;
        return ResponseEntity.status(status).body(new ApiError("NOTIFICATION_" + exception.reason().name(),
                exception.getMessage(), request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiError> handleMaxUpload(MaxUploadSizeExceededException exception, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(new ApiError(
                "ATTACHMENT_TOO_LARGE", "Attachment exceeds the 10 MB limit",
                request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(AttachmentException.class)
    ResponseEntity<ApiError> handleAttachment(AttachmentException exception, HttpServletRequest request) {
        HttpStatus status = switch (exception.reason()) {
            case INVALID_FILE, LIMIT_EXCEEDED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case TOO_LARGE -> HttpStatus.PAYLOAD_TOO_LARGE;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case NOT_DRAFT, ALREADY_BOUND, INVALID_BINDING, PERSISTENCE_CONFLICT -> HttpStatus.CONFLICT;
            case STORAGE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).body(new ApiError(exception.reason().name(), exception.getMessage(),
                request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ApiError> handleDatabase(DataAccessException exception, HttpServletRequest request) {
        LOG.error("Persistence operation failed for {} {}", request.getMethod(), request.getRequestURI(), exception);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ApiError(
                "PERSISTENCE_SERVICE_UNAVAILABLE", "Persistence service unavailable",
                request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(AdminManagementException.class)
    ResponseEntity<ApiError> handleAdmin(AdminManagementException exception, HttpServletRequest request) {
        HttpStatus status = switch (exception.reason()) {
            case IDENTITY_REVIEW_NOT_FOUND, USER_NOT_FOUND, ROLE_NOT_FOUND, DEPARTMENT_NOT_FOUND,
                    WORKFLOW_TEMPLATE_NOT_FOUND, WORKFLOW_TEMPLATE_VERSION_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case IDENTITY_REVIEW_ACCESS_DENIED, ROOT_ADMIN_PROTECTED, SYSTEM_ADMIN_GOVERNANCE_REQUIRED,
                    SELF_IDENTITY_REVIEW_FORBIDDEN, SELF_ACCOUNT_STATE_CHANGE_FORBIDDEN,
                    SELF_ROLE_CHANGE_FORBIDDEN -> HttpStatus.FORBIDDEN;
            case INVALID_QUERY, WORKFLOW_TEMPLATE_INVALID -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(new ApiError(exception.reason().name(), exception.getMessage(),
                request.getRequestURI(), Instant.now(), exception.details()));
    }

    @ExceptionHandler(UserIdentityException.class)
    ResponseEntity<ApiError> handleIdentity(UserIdentityException exception, HttpServletRequest request) {
        HttpStatus status = switch(exception.reason()) {
            case IDENTITY_ALREADY_EXISTS -> HttpStatus.CONFLICT;
            case VALIDATION_FAILED, REQUESTED_DEPARTMENT_UNAVAILABLE, REQUESTED_ROLE_UNAVAILABLE -> HttpStatus.UNPROCESSABLE_ENTITY;
            case REGISTRATION_DISABLED -> HttpStatus.FORBIDDEN;
            case REGISTRATION_SERVICE_UNAVAILABLE, PROFILE_SERVICE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).body(new ApiError(exception.reason().name(), exception.getMessage(), request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException exception, HttpServletRequest request) {
        return ResponseEntity.unprocessableEntity().body(new ApiError("VALIDATION_FAILED", "Request validation failed", request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(ApplicationPortalException.class)
    ResponseEntity<ApiError> handleApplicationPortal(ApplicationPortalException exception,
                                                     HttpServletRequest request) {
        HttpStatus status = switch (exception.reason()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST -> HttpStatus.UNPROCESSABLE_ENTITY;
            case TEMPLATE_UNAVAILABLE -> HttpStatus.CONFLICT;
            case STATE_CONFLICT, VERSION_CONFLICT, IDEMPOTENCY_CONFLICT,
                    PERSISTENCE_CONFLICT -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(new ApiError(exception.reason().name(),
                exception.getMessage(), request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(SubmissionValidationException.class)
    ResponseEntity<ApiError> handleSubmissionValidation(SubmissionValidationException exception,
                                                        HttpServletRequest request) {
        return ResponseEntity.unprocessableEntity().body(new ApiError(exception.ruleCode(),
                exception.getMessage(), request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(WorkflowSubmissionException.class)
    ResponseEntity<ApiError> handleWorkflowSubmission(WorkflowSubmissionException exception,
                                                      HttpServletRequest request) {
        HttpStatus status = switch (exception.reason()) {
            case APPLICATION_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case ACTOR_NOT_APPLICANT -> HttpStatus.FORBIDDEN;
            case APPLICATION_NOT_DRAFT, DRAFT_VERSION_CONFLICT, DRAFT_CHANGED_DURING_SUBMISSION,
                    IDEMPOTENCY_CONFLICT, IDEMPOTENCY_IN_PROGRESS, IDEMPOTENCY_RESULT_INVALID,
                    NO_APPLICABLE_NODE, APPROVER_RESOLUTION_FAILED, APPROVER_CARDINALITY_INVALID,
                    PERSISTENCE_CONFLICT -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(new ApiError(exception.reason().name(),
                exception.getMessage(), request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(WorkflowTaskActionException.class)
    ResponseEntity<ApiError> handleWorkflowTaskAction(
            WorkflowTaskActionException exception,
            HttpServletRequest request) {
        HttpStatus status = switch (exception.reason()) {
            case INVALID_QUERY -> HttpStatus.UNPROCESSABLE_ENTITY;
            case TASK_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case ACTOR_NOT_ASSIGNEE, SELF_APPROVAL_FORBIDDEN -> HttpStatus.FORBIDDEN;
            case IDEMPOTENCY_CONFLICT, IDEMPOTENCY_IN_PROGRESS, WORKFLOW_NOT_PENDING,
                    TASK_NOT_ACTIONABLE, RELATIONSHIP_CONFLICT, NEXT_TASK_ALREADY_EXISTS,
                    ASSIGNEE_SNAPSHOT_INVALID, SNAPSHOT_INVALID, PERSISTENCE_CONFLICT,
                    IDEMPOTENCY_RESULT_INVALID -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(new ApiError(
                exception.reason().name(), exception.getMessage(), request.getRequestURI(), Instant.now()));
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiError> handleAuthentication(
            AuthenticationException exception,
            HttpServletRequest request) {
        var error = new ApiError(
                "AUTHENTICATION_FAILED",
                "Authentication failed",
                request.getRequestURI(),
                Instant.now());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(error);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> handleValidation(
            MethodArgumentNotValidException exception,
            HttpServletRequest request) {
        var error = new ApiError(
                "VALIDATION_FAILED",
                "Request validation failed",
                request.getRequestURI(),
                Instant.now());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(error);
    }

    @ExceptionHandler(UserAvatarException.class)
    ResponseEntity<ApiError> handleAvatar(UserAvatarException exception, HttpServletRequest request) {
        HttpStatus status = switch (exception.reason()) {
            case INVALID_FILE -> HttpStatus.UNPROCESSABLE_ENTITY;
            case TOO_LARGE -> HttpStatus.PAYLOAD_TOO_LARGE;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case STORAGE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).body(new ApiError(
                "AVATAR_" + exception.reason().name(), exception.getMessage(),
                request.getRequestURI(), Instant.now()));
    }
}
