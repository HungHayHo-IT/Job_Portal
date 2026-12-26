package com.example.BE.exception;

import com.example.BE.exception.ApiExceptions.BadRequestException;
import com.example.BE.exception.ApiExceptions.ConflictException;
import com.example.BE.exception.ApiExceptions.ForbiddenOperationException;
import com.example.BE.exception.ApiExceptions.ResourceNotFoundException;
import com.fasterxml.jackson.core.JsonProcessingException;
import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final String INTERNAL_ERROR_MESSAGE =
            "An unexpected error occurred. Please try again later.";
    private static final String MALFORMED_REQUEST_MESSAGE =
            "Malformed request payload or invalid parameter";

    @ExceptionHandler({ResourceNotFoundException.class, EntityNotFoundException.class})
    public ResponseEntity<ProblemDetail> handleNotFound(
            Exception exception, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.NOT_FOUND,
                "not-found",
                "Resource Not Found",
                safeDetail(exception.getMessage(), "Resource not found"),
                request,
                null);
    }

    @ExceptionHandler({ForbiddenOperationException.class, AccessDeniedException.class})
    public ResponseEntity<ProblemDetail> handleForbidden(
            Exception exception, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.FORBIDDEN,
                "forbidden",
                "Access Denied",
                safeDetail(exception.getMessage(), "Access denied"),
                request,
                null);
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ProblemDetail> handleConflict(
            ConflictException exception, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.CONFLICT,
                "conflict",
                "Conflict",
                safeDetail(exception.getMessage(), "Request conflicts with current resource state"),
                request,
                null);
    }

    @ExceptionHandler(RegistrationValidationException.class)
    public ResponseEntity<ProblemDetail> handleRegistrationConflict(
            RegistrationValidationException exception, HttpServletRequest request) {
        Map<String, String> errors = exception.getErrors();
        String detail = joinMessages(errors, "Registration validation failed");
        return buildProblem(
                HttpStatus.CONFLICT,
                "conflict",
                "Registration Conflict",
                detail,
                request,
                errors);
    }

    @ExceptionHandler({BadRequestException.class, IllegalArgumentException.class})
    public ResponseEntity<ProblemDetail> handleBadRequest(
            Exception exception, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.BAD_REQUEST,
                "bad-request",
                "Bad Request",
                safeDetail(exception.getMessage(), "Invalid request"),
                request,
                null);
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            JsonProcessingException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<ProblemDetail> handleMalformedRequest(
            Exception exception, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.BAD_REQUEST,
                "bad-request",
                "Bad Request",
                MALFORMED_REQUEST_MESSAGE,
                request,
                null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception, HttpServletRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
            String message = safeDetail(fieldError.getDefaultMessage(), "Invalid value");
            errors.merge(fieldError.getField(), message, (a, b) -> a + "; " + b);
        }
        return buildProblem(
                HttpStatus.BAD_REQUEST,
                "validation-failed",
                "Validation Failed",
                joinMessages(errors, "Validation failed"),
                request,
                errors);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ProblemDetail> handleHandlerMethodValidation(
            HandlerMethodValidationException exception, HttpServletRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (ParameterValidationResult result : exception.getAllValidationResults()) {
            String paramName = safeDetail(result.getMethodParameter().getParameterName(), "parameter");
            String combinedMessage = result.getResolvableErrors().stream()
                    .map(error -> safeDetail(error.getDefaultMessage(), "Invalid value"))
                    .collect(Collectors.joining("; "));
            errors.merge(paramName, safeDetail(combinedMessage, "Invalid value"), (a, b) -> a + "; " + b);
        }
        return buildProblem(
                HttpStatus.BAD_REQUEST,
                "validation-failed",
                "Validation Failed",
                joinMessages(errors, "Validation failed"),
                request,
                errors);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(
            Exception exception, HttpServletRequest request) {
        String method = request != null ? request.getMethod() : "UNKNOWN";
        String uri = request != null ? request.getRequestURI() : "UNKNOWN";
        log.error("Unhandled exception on {} {}", method, uri, exception);
        return buildProblem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "internal-server-error",
                "Internal Server Error",
                INTERNAL_ERROR_MESSAGE,
                request,
                null);
    }

    private ResponseEntity<ProblemDetail> buildProblem(
            HttpStatus status,
            String errorType,
            String title,
            String detail,
            HttpServletRequest request,
            Map<String, String> fieldErrors) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("urn:jobportal:error:" + errorType));
        problem.setTitle(title);
        if (request != null && request.getRequestURI() != null) {
            problem.setInstance(URI.create(request.getRequestURI()));
        }
        // Giữ field message để tương thích ngược với AuthContext.jsx và các màn FE đang đọc error.response.data?.message.
        problem.setProperty("message", detail);
        problem.setProperty("timestamp", Instant.now());
        if (fieldErrors != null && !fieldErrors.isEmpty()) {
            problem.setProperty("errors", fieldErrors);
        }
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private String safeDetail(String message, String fallback) {
        return (message == null || message.isBlank()) ? fallback : message;
    }

    private String joinMessages(Map<String, String> errors, String fallback) {
        if (errors == null || errors.isEmpty()) {
            return fallback;
        }
        String joined = errors.values().stream()
                .filter(Objects::nonNull)
                .filter(msg -> !msg.isBlank())
                .collect(Collectors.joining("; "));
        return safeDetail(joined, fallback);
    }
}
