package com.logiflow.driver.controller.error;

import com.logiflow.driver.domain.exception.account.AccountAlreadyActivatedException;
import com.logiflow.driver.domain.exception.account.EmailAlreadyUsedException;
import com.logiflow.driver.domain.exception.account.IdentityServiceUnavailableException;
import com.logiflow.driver.domain.exception.delivery.DeliveryInterruptedException;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.driver.RegistrationNumberAlreadyUsedException;
import com.logiflow.driver.domain.exception.incident.IdempotencyConflictException;
import com.logiflow.driver.domain.exception.incident.IncidentNotFoundException;
import com.logiflow.driver.domain.exception.mission.DriverNotArrivedException;
import com.logiflow.driver.domain.exception.mission.MissionCompletedException;
import com.logiflow.driver.domain.exception.mission.MissionNotAcknowledgedException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.exception.mission.NextAttemptTooEarlyException;
import com.logiflow.driver.domain.exception.mission.WaitNotOverException;
import com.logiflow.driver.domain.exception.route.RouteNotFoundException;
import com.logiflow.driver.domain.exception.route.RouteNotStartedException;
import com.logiflow.driver.domain.exception.route.RouteUpdateNotAcknowledgedException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.exception.shift.AccountSuspendedException;
import com.logiflow.driver.domain.exception.shift.DriverOfflineException;
import com.logiflow.driver.domain.exception.shift.ParcelsAwaitingTransferException;
import com.logiflow.driver.domain.exception.transfer.HandoverNotConfirmedException;
import com.logiflow.driver.domain.exception.transfer.TransferNotFoundException;
import com.logiflow.driver.domain.exception.transfer.TransferWithoutReceiverException;
import com.logiflow.driver.domain.exception.update.DriverBusyException;
import com.logiflow.driver.domain.exception.update.DriverVersionConflictException;
import com.logiflow.driver.dto.ApiError;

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

// Error codes of the Driver Service contract, section 7.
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
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                exception.getMessage(), request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadableBody(HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "The request body is missing or malformed.", request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> invalidParameter(HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "A request parameter is invalid.", request);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiError> missingHeader(
            MissingRequestHeaderException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "The header " + exception.getHeaderName() + " is required.", request);
    }

    @ExceptionHandler(DriverNotFoundException.class)
    public ResponseEntity<ApiError> notFound(
            DriverNotFoundException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.NOT_FOUND, "DRIVER_NOT_FOUND",
                exception.getMessage(), request);
    }

    @ExceptionHandler(MissionNotFoundException.class)
    public ResponseEntity<ApiError> missionNotFound(
            MissionNotFoundException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.NOT_FOUND, "MISSION_NOT_FOUND",
                exception.getMessage(), request);
    }

    @ExceptionHandler(RouteNotFoundException.class)
    public ResponseEntity<ApiError> routeNotFound(
            RouteNotFoundException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.NOT_FOUND, "ROUTE_NOT_FOUND",
                exception.getMessage(), request);
    }

    @ExceptionHandler(IncidentNotFoundException.class)
    public ResponseEntity<ApiError> incidentNotFound(
            IncidentNotFoundException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.NOT_FOUND, "INCIDENT_NOT_FOUND",
                exception.getMessage(), request);
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<ApiError> idempotencyConflict(
            IdempotencyConflictException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                exception.getMessage(), request);
    }

    @ExceptionHandler(MissionCompletedException.class)
    public ResponseEntity<ApiError> missionCompleted(
            MissionCompletedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "MISSION_COMPLETED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(MissionRemovedException.class)
    public ResponseEntity<ApiError> missionRemoved(
            MissionRemovedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "MISSION_REMOVED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(MissionNotAcknowledgedException.class)
    public ResponseEntity<ApiError> missionNotAcknowledged(
            MissionNotAcknowledgedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "MISSION_NOT_ACKNOWLEDGED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(DriverNotArrivedException.class)
    public ResponseEntity<ApiError> driverNotArrived(
            DriverNotArrivedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "DRIVER_NOT_ARRIVED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(WaitNotOverException.class)
    public ResponseEntity<ApiError> waitNotOver(
            WaitNotOverException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "WAIT_NOT_OVER",
                exception.getMessage(), request);
    }

    @ExceptionHandler(NextAttemptTooEarlyException.class)
    public ResponseEntity<ApiError> nextAttemptTooEarly(
            NextAttemptTooEarlyException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "NEXT_ATTEMPT_TOO_EARLY",
                exception.getMessage(), request);
    }

    @ExceptionHandler(TransferNotFoundException.class)
    public ResponseEntity<ApiError> transferNotFound(
            TransferNotFoundException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.NOT_FOUND, "TRANSFER_NOT_FOUND",
                exception.getMessage(), request);
    }

    @ExceptionHandler(TransferWithoutReceiverException.class)
    public ResponseEntity<ApiError> transferWithoutReceiver(
            TransferWithoutReceiverException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "TRANSFER_WITHOUT_RECEIVER",
                exception.getMessage(), request);
    }

    @ExceptionHandler(RouteUpdateNotAcknowledgedException.class)
    public ResponseEntity<ApiError> routeUpdateNotAcknowledged(
            RouteUpdateNotAcknowledgedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "ROUTE_UPDATE_NOT_ACKNOWLEDGED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(HandoverNotConfirmedException.class)
    public ResponseEntity<ApiError> handoverNotConfirmed(
            HandoverNotConfirmedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "HANDOVER_NOT_CONFIRMED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(DeliveryInterruptedException.class)
    public ResponseEntity<ApiError> deliveryInterrupted(
            DeliveryInterruptedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "DELIVERY_INTERRUPTED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(StopNotNextException.class)
    public ResponseEntity<ApiError> stopNotNext(
            StopNotNextException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "STOP_NOT_NEXT",
                exception.getMessage(), request);
    }

    @ExceptionHandler(RouteNotStartedException.class)
    public ResponseEntity<ApiError> routeNotStarted(
            RouteNotStartedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "ROUTE_NOT_STARTED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(DriverOfflineException.class)
    public ResponseEntity<ApiError> driverOffline(
            DriverOfflineException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "DRIVER_OFFLINE",
                exception.getMessage(), request);
    }

    @ExceptionHandler(EmailAlreadyUsedException.class)
    public ResponseEntity<ApiError> emailAlreadyUsed(
            EmailAlreadyUsedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "EMAIL_ALREADY_USED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(RegistrationNumberAlreadyUsedException.class)
    public ResponseEntity<ApiError> registrationNumberAlreadyUsed(
            RegistrationNumberAlreadyUsedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "REGISTRATION_NUMBER_ALREADY_USED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(AccountAlreadyActivatedException.class)
    public ResponseEntity<ApiError> accountAlreadyActivated(
            AccountAlreadyActivatedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "ACCOUNT_ALREADY_ACTIVATED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(DriverVersionConflictException.class)
    public ResponseEntity<ApiError> versionConflict(
            DriverVersionConflictException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "VERSION_CONFLICT",
                exception.getMessage(), request);
    }

    @ExceptionHandler(DriverBusyException.class)
    public ResponseEntity<ApiError> driverBusy(
            DriverBusyException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "DRIVER_BUSY",
                exception.getMessage(), request);
    }

    @ExceptionHandler(ParcelsAwaitingTransferException.class)
    public ResponseEntity<ApiError> parcelsAwaitingTransfer(
            ParcelsAwaitingTransferException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "PARCELS_AWAITING_TRANSFER",
                exception.getMessage(), request);
    }

    @ExceptionHandler(AccountSuspendedException.class)
    public ResponseEntity<ApiError> accountSuspended(
            AccountSuspendedException exception, HttpServletRequest request
    ) {
        return error(HttpStatus.CONFLICT, "ACCOUNT_SUSPENDED",
                exception.getMessage(), request);
    }

    @ExceptionHandler(IdentityServiceUnavailableException.class)
    public ResponseEntity<ApiError> identityUnavailable(
            IdentityServiceUnavailableException exception, HttpServletRequest request
    ) {
        LOGGER.warn("Keycloak operation failed: {}", exception.getMessage(), exception);

        return error(HttpStatus.SERVICE_UNAVAILABLE, "IDENTITY_SERVICE_UNAVAILABLE",
                "The driver account service is unavailable. Please try again.", request);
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
