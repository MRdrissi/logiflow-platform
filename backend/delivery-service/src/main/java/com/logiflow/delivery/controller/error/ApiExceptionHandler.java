package com.logiflow.delivery.controller.error;

import com.logiflow.delivery.application.idempotency.IdempotencyConflictException;
import com.logiflow.delivery.domain.exception.code.CodeRefusedException;
import com.logiflow.delivery.domain.exception.code.CodeResendRefusedException;
import com.logiflow.delivery.domain.exception.delivery.DeliveryNotFoundException;
import com.logiflow.delivery.domain.exception.delivery.DeliveryOwnershipException;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.exception.event.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.exception.quote.QuoteInvalidException;
import com.logiflow.delivery.domain.exception.quote.QuoteMismatchException;
import com.logiflow.delivery.domain.exception.routing.AddressNotResolvedException;
import com.logiflow.delivery.domain.exception.routing.DeliveryNotFeasibleException;
import com.logiflow.delivery.domain.exception.routing.RoutingServiceUnavailableException;
import com.logiflow.delivery.domain.exception.validation.InvalidCancellationReasonException;
import com.logiflow.delivery.domain.exception.validation.InvalidParcelDimensionsException;
import com.logiflow.delivery.domain.exception.validation.InvalidTimeWindowException;
import com.logiflow.delivery.dto.ApiError;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Clock;

// Error codes of the Delivery Service contract, section 9.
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
        String code = "VALIDATION_ERROR";

        if (exception instanceof InvalidCancellationReasonException) {
            code = "INVALID_CANCELLATION_REASON";
        } else if (exception instanceof InvalidTimeWindowException) {
            code = "INVALID_TIME_WINDOW";
        } else if (exception instanceof InvalidParcelDimensionsException) {
            code = "INVALID_PARCEL_DIMENSIONS";
        }

        return error(HttpStatus.BAD_REQUEST, code, exception.getMessage(), request);
    }

    @ExceptionHandler({MissingRequestHeaderException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiError> invalidParameter(HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "Invalid parameter or missing header.", request);
    }

    @ExceptionHandler({DeliveryNotFoundException.class, DeliveryOwnershipException.class})
    public ResponseEntity<ApiError> invisible(HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, "DELIVERY_NOT_FOUND", "Delivery not found.", request);
    }

    @ExceptionHandler(DeliveryVersionConflictException.class)
    public ResponseEntity<ApiError> versionConflict(HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, "VERSION_CONFLICT",
                "The delivery has changed. Refresh its details.", request);
    }

    @ExceptionHandler(InvalidDeliveryStateException.class)
    public ResponseEntity<ApiError> invalidState(HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, "INVALID_DELIVERY_STATE",
                "The current state of the delivery does not allow this action.", request);
    }

    @ExceptionHandler(CodeRefusedException.class)
    public ResponseEntity<ApiError> codeRefused(
            CodeRefusedException exception, HttpServletRequest request
    ) {
        return switch (exception.reason()) {
            case WRONG -> error(HttpStatus.CONFLICT, "CODE_INVALID",
                    "This code is not correct.", request);
            case EXPIRED -> error(HttpStatus.CONFLICT, "CODE_EXPIRED",
                    "This code has expired. Ask for another one.", request);
            case BLOCKED -> error(HttpStatus.CONFLICT, "CODE_BLOCKED",
                    "Too many errors. Ask for another code.", request);
            case ALREADY_USED -> error(HttpStatus.CONFLICT, "CODE_ALREADY_USED",
                    "The code was already used.", request);
        };
    }

    @ExceptionHandler(CodeResendRefusedException.class)
    public ResponseEntity<ApiError> resendRefused(
            CodeResendRefusedException exception, HttpServletRequest request
    ) {
        return switch (exception.reason()) {
            case TOO_SOON -> error(HttpStatus.CONFLICT, "CODE_RESEND_TOO_SOON",
                    "Wait before asking for another code.", request);
            case LIMIT_REACHED -> error(HttpStatus.CONFLICT, "CODE_RESEND_LIMIT_REACHED",
                    "No other code can be sent.", request);
            case ALREADY_USED -> error(HttpStatus.CONFLICT, "CODE_ALREADY_USED",
                    "The code was already used.", request);
        };
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<ApiError> commandConflict(HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                "This command key was already used for different input.", request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadableBody(HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "The request body is missing or malformed.", request);
    }

    @ExceptionHandler(QuoteInvalidException.class)
    public ResponseEntity<ApiError> quoteInvalid(
            QuoteInvalidException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "QUOTE_INVALID", exception.getMessage(), request);
    }

    @ExceptionHandler(QuoteMismatchException.class)
    public ResponseEntity<ApiError> quoteMismatch(
            QuoteMismatchException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "QUOTE_MISMATCH", exception.getMessage(), request);
    }

    @ExceptionHandler(AddressNotResolvedException.class)
    public ResponseEntity<ApiError> addressNotResolved(
            AddressNotResolvedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.UNPROCESSABLE_CONTENT, "ADDRESS_NOT_RESOLVED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(DeliveryNotFeasibleException.class)
    public ResponseEntity<ApiError> notFeasible(
            DeliveryNotFeasibleException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.UNPROCESSABLE_CONTENT, "DELIVERY_NOT_FEASIBLE",
                exception.getMessage(), request);
    }

    @ExceptionHandler(RoutingServiceUnavailableException.class)
    public ResponseEntity<ApiError> routingUnavailable(
            RoutingServiceUnavailableException exception, HttpServletRequest request
    ) {
        LOGGER.warn("Quote refused: {}", exception.getMessage(), exception);

        return error(HttpStatus.SERVICE_UNAVAILABLE, "ROUTING_SERVICE_UNAVAILABLE",
                "The route cannot be calculated right now. Please try again.", request);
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
        return ResponseEntity.status(status).body(new ApiError(
                status.value(), code, message, request.getRequestURI(), clock.instant()));
    }
}
