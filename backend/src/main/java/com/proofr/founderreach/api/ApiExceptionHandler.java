package com.proofr.founderreach.api;

import com.fasterxml.jackson.databind.JsonMappingException;
import jakarta.validation.ConstraintViolationException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException exception) {
        return ResponseEntity.status(exception.status().value()).body(new ErrorResponse(
                exception.code(), safeMessage(exception.getMessage()), exception.fieldErrors()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException exception) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError error : exception.getBindingResult().getFieldErrors()) {
            if (error.getDefaultMessage() != null) {
                fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
            }
        }
        return ResponseEntity.badRequest().body(new ErrorResponse(
                "VALIDATION_FAILED",
                "Some information is missing or invalid. Please check the highlighted fields.",
                fieldErrors));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraintViolation(ConstraintViolationException exception) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        exception.getConstraintViolations().forEach(violation -> {
            if (violation.getMessage() != null) {
                fieldErrors.putIfAbsent(violation.getPropertyPath().toString(), violation.getMessage());
            }
        });
        return ResponseEntity.badRequest().body(new ErrorResponse(
                "VALIDATION_FAILED",
                "Some information is missing or invalid. Please check the highlighted fields.",
                fieldErrors));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableRequest(HttpMessageNotReadableException exception) {
        return ResponseEntity.badRequest().body(new ErrorResponse(
                "INVALID_REQUEST",
                "Some information is missing or invalid. Please check the highlighted fields.",
                jsonFieldErrors(exception)));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleInvalidPathValue(MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.badRequest().body(new ErrorResponse(
                "INVALID_REQUEST",
                "Some information is missing or invalid. Please check the highlighted fields.",
                Map.of(exception.getName(), "Enter a valid value.")));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleUploadTooLarge(MaxUploadSizeExceededException exception) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(new ErrorResponse(
                "RESUME_FILE_TOO_LARGE",
                "The resume exceeds the 10 MB limit. Choose a smaller PDF or DOCX file.",
                Map.of("file", "Choose a file up to 10 MB.")));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> handleStatusException(ResponseStatusException exception) {
        int status = exception.getStatusCode().value();
        if (status == HttpStatus.BAD_REQUEST.value()) {
            return ResponseEntity.unprocessableEntity().body(new ErrorResponse(
                    "BUSINESS_RULE_VIOLATION", safeMessage(exception.getReason()), Map.of()));
        }
        String code = "HTTP_" + status;
        String message;
        if (status == HttpStatus.UNAUTHORIZED.value()) {
            message = "Your session has expired. Please log in again.";
        } else if (status == HttpStatus.FORBIDDEN.value()) {
            message = "You don't have permission to perform this action.";
        } else if (status == HttpStatus.NOT_FOUND.value()) {
            message = "This record could not be found. It may have been removed.";
        } else if (status == HttpStatus.CONFLICT.value()) {
            message = "This action conflicts with the current record state. Refresh and try again.";
        } else if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
            message = "Too many requests. Please wait and try again.";
        } else if (status >= HttpStatus.INTERNAL_SERVER_ERROR.value()) {
            message = "The server could not complete this request. Please try again later.";
        } else {
            message = "The request could not be completed. Please try again.";
        }
        return ResponseEntity.status(exception.getStatusCode()).body(new ErrorResponse(code, message, Map.of()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception exception) {
        LOGGER.error("Unhandled API exception", exception);
        return ResponseEntity.internalServerError().body(new ErrorResponse(
                "INTERNAL_ERROR",
                "The server could not complete this request. Please try again later.",
                Map.of()));
    }

    private static String safeMessage(String message) {
        return message == null || message.isBlank()
                ? "The request could not be completed. Please try again."
                : message;
    }

    private static Map<String, String> jsonFieldErrors(HttpMessageNotReadableException exception) {
        Throwable cause = exception;
        while (cause != null && !(cause instanceof JsonMappingException)) {
            cause = cause.getCause();
        }
        if (!(cause instanceof JsonMappingException mappingException)) return Map.of();
        StringBuilder field = new StringBuilder();
        for (JsonMappingException.Reference reference : mappingException.getPath()) {
            if (reference.getFieldName() != null) {
                if (!field.isEmpty()) field.append('.');
                field.append(reference.getFieldName());
            } else if (reference.getIndex() >= 0) {
                field.append('[').append(reference.getIndex()).append(']');
            }
        }
        return field.isEmpty() ? Map.of() : Map.of(field.toString(), "Enter a valid value.");
    }

    public record ErrorResponse(String code, String message, Map<String, String> fieldErrors) {}
}
