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

import java.time.Instant;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ApplicationPortalException.class)
    ResponseEntity<ApiError> handleApplicationPortal(ApplicationPortalException exception,
                                                     HttpServletRequest request) {
        HttpStatus status = switch (exception.reason()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST -> HttpStatus.UNPROCESSABLE_ENTITY;
            case TEMPLATE_UNAVAILABLE -> HttpStatus.CONFLICT;
            case PERSISTENCE_CONFLICT -> HttpStatus.CONFLICT;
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
}
