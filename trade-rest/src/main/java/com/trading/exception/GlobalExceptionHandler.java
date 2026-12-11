package com.trading.exception;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

import com.trading.repository.InvalidPaginationException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(com.trading.upload.CoinUploadException.class)
    public ResponseEntity<ApiError> handleCoinUpload(com.trading.upload.CoinUploadException exception, HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.problems().forEach(p -> fields.merge("record[" + p.record() + "]." + p.field(), p.code(), (a, b) -> a + ", " + b));
        return error(exception.status(), exception.status().getReasonPhrase(), exception.getMessage(), request, fields, exception);
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> handleUploadLimit(Exception exception, HttpServletRequest request) {
        return error(HttpStatus.CONTENT_TOO_LARGE, "Upload too large", "The upload exceeds the configured size limit.", request, Map.of(), exception);
    }

    @ExceptionHandler(org.springframework.web.multipart.support.MissingServletRequestPartException.class)
    public ResponseEntity<ApiError> handleMissingPart(Exception exception, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Invalid upload", "A required upload part is missing.", request, Map.of(), exception);
    }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> handleUploadMediaType(Exception exception, HttpServletRequest request) {
        String message = request.getRequestURI().equals("/api/mutual-fund-txns/zerodha-upload")
                ? "Use multipart form data with a file part." : "Request content type is not supported.";
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type", message, request, Map.of(), exception);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(
            MethodArgumentNotValidException exception, HttpServletRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError error : exception.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return error(HttpStatus.BAD_REQUEST, "Validation failed", "Request validation failed.",
                request, fieldErrors, exception);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraintViolation(
            ConstraintViolationException exception, HttpServletRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        exception.getConstraintViolations().forEach(violation ->
                fieldErrors.put(violation.getPropertyPath().toString(), violation.getMessage()));
        return error(HttpStatus.BAD_REQUEST, "Validation failed", "Request validation failed.",
                request, fieldErrors, exception);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableRequest(
            HttpMessageNotReadableException exception, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Invalid request", "Request body is invalid.",
                request, Map.of(), exception);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> handleStatus(
            ResponseStatusException exception, HttpServletRequest request) {
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
        String message = exception.getReason() == null ? status.getReasonPhrase() : exception.getReason();
        return error(status, status.getReasonPhrase(), message, request, Map.of(), exception);
    }

    @ExceptionHandler(InvalidReferenceException.class)
    public ResponseEntity<ApiError> handleInvalidReference(
            InvalidReferenceException exception, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Invalid reference", exception.getMessage(),
                request, Map.of(), exception);
    }

    @ExceptionHandler(InvalidPaginationException.class)
    public ResponseEntity<ApiError> handleInvalidPagination(
            InvalidPaginationException exception, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Invalid pagination", exception.getMessage(),
                request, Map.of(), exception);
    }

    @ExceptionHandler(com.trading.repository.CoinUploadStateException.class)
    public ResponseEntity<ApiError> handleCoinState(com.trading.repository.CoinUploadStateException exception, HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, "Upload conflict", exception.getMessage(), request, Map.of(), exception);
    }

    @ExceptionHandler(EmptyResultDataAccessException.class)
    public ResponseEntity<ApiError> handleMissingResource(
            EmptyResultDataAccessException exception, HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, "Not found", "Requested resource was not found.",
                request, Map.of(), exception);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataConstraint(
            DataIntegrityViolationException exception, HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Invalid request", "Request violates a data constraint.",
                request, Map.of(), exception);
    }

    @ExceptionHandler(com.trading.recovery.RecoveryException.class)
    public ResponseEntity<ApiError> handleRecovery(com.trading.recovery.RecoveryException exception, HttpServletRequest request) {
        return error(exception.status(), exception.status().getReasonPhrase(), exception.getMessage(),
                request, Map.of(), exception);
    }

    @ExceptionHandler({org.springframework.web.servlet.resource.NoResourceFoundException.class,
            org.springframework.web.servlet.NoHandlerFoundException.class})
    public ResponseEntity<ApiError> handleUnknownRoute(Exception exception, HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, "Not found", "Requested resource was not found.",
                request, Map.of(), exception);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(
            Exception exception, HttpServletRequest request) {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error",
                "An unexpected error occurred.", request, Map.of(), exception);
    }

    private ResponseEntity<ApiError> error(HttpStatus status, String error, String message,
                                           HttpServletRequest request,
                                           Map<String, String> fieldErrors,
                                           Exception exception) {
        if (status.is5xxServerError()) {
            logger.error("REST API error [{}] for {} {}: {}", status.value(), request.getMethod(),
                    request.getRequestURI(), message, exception);
        } else {
            logger.warn("REST API validation/client error [{}] for {} {}: {}", status.value(), request.getMethod(),
                    request.getRequestURI(), message);
        }
        return ResponseEntity.status(status)
                .body(new ApiError(status.value(), error, message, request.getRequestURI(), fieldErrors));
    }
}
