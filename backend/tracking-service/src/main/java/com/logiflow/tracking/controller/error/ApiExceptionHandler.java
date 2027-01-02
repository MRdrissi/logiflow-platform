package com.logiflow.tracking.controller.error;

import com.logiflow.tracking.domain.TrackingNotFoundException;
import com.logiflow.tracking.dto.ApiError;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Clock;

// Error codes of the Tracking Service contract, section 6.
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final Clock clock;

    public ApiExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> invalidInput(
            IllegalArgumentException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", exception.getMessage(), request);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiError> unreadable(HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "The request is missing a value or malformed.", request);
    }

    @ExceptionHandler(TrackingNotFoundException.class)
    public ResponseEntity<ApiError> notFound(
            TrackingNotFoundException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.NOT_FOUND, "TRACKING_NOT_FOUND", exception.getMessage(), request);
    }

    // The screen of a stream is closed: nobody reads an answer.
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void disconnected() {
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(
            Exception exception, HttpServletRequest request
    ) throws Exception {

        // Spring already gives its own errors (404, 405, 415) the right status.
        if (exception instanceof ErrorResponse) {
            throw exception;
        }

        LOGGER.error("Unexpected error", exception);

        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "An unexpected error occurred.", request);
    }

    private ResponseEntity<ApiError> error(
            HttpStatus status, String code, String message, HttpServletRequest request
    ) {
        // Also for a stream that is refused.
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(new ApiError(
                status.value(), code, message, request.getRequestURI(), clock.instant()));
    }
}
