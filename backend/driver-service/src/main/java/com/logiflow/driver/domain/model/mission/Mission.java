package com.logiflow.driver.domain.model.mission;

import com.logiflow.driver.domain.exception.mission.DriverNotArrivedException;
import com.logiflow.driver.domain.exception.mission.MissionNotAcknowledgedException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.exception.mission.NextAttemptTooEarlyException;
import com.logiflow.driver.domain.exception.mission.WaitNotOverException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

// Assignment of one delivery to one driver. The fields are exactly the Mission body
// of the Driver Service contract, section 3.
public record Mission(
        UUID deliveryId,
        String reference,
        MissionStatus status,
        Route route,
        Stop pickup,
        Stop destination,
        Parcel parcel,
        Instant assignedAt,
        Instant acknowledgedAt,
        // The driver asked to leave for the pickup.
        Instant pickupRequestedAt,
        // The delivery service accepted the departure.
        Instant pickupStartedAt,
        // The driver arrived at the pickup. The parcel is not collected yet.
        Instant pickupReachedAt,
        // The same three steps for the drop-off, with the parcel on board.
        Instant dropOffRequestedAt,
        Instant dropOffStartedAt,
        Instant dropOffReachedAt,
        // The parcel can no longer be handed over: it must go back to its sender.
        Instant returnRequiredAt,
        Instant returnRequestedAt,
        Instant returnStartedAt,
        Instant returnReachedAt,
        // The handover to the recipient, or the closure of a FAILED mission.
        Instant completedAt,
        Instant removedAt,
        // Of the current operation. After a failed one, no next attempt means that none is planned.
        int failedAttempts,
        Instant nextAttemptAt
) {

    // The driver never has to wait longer, and may not give up sooner.
    public static final Duration WAIT = Duration.ofMinutes(10);

    // Not named isRemoved: Jackson would add it to the body.
    public boolean removed() {
        return removedAt != null;
    }

    // The exact addresses are useful until the day of the route is over. A mission still open
    // after that day keeps them.
    public Mission asSeenOn(LocalDate today) {
        if (completedAt == null && removedAt == null || !today.isAfter(route.date())) {
            return this;
        }
        return new Mission(deliveryId, reference, status, route, pickup.cityOnly(),
                destination.cityOnly(), parcel, assignedAt, acknowledgedAt, pickupRequestedAt,
                pickupStartedAt, pickupReachedAt, dropOffRequestedAt, dropOffStartedAt,
                dropOffReachedAt, returnRequiredAt, returnRequestedAt, returnStartedAt,
                returnReachedAt, completedAt, removedAt, failedAttempts, nextAttemptAt);
    }

    // The shift and the rank in the route are checked with the command. A completed mission
    // passes: its departures were already requested, so the command only repeats them.
    public void requireReadyForDeparture() {
        if (removed()) {
            throw new MissionRemovedException();
        }
        // Neither the pickup nor the drop-off is possible before the transfer.
        if (status == MissionStatus.INCOMING) {
            throw new StopNotNextException();
        }
        if (status == MissionStatus.ASSIGNED) {
            throw new MissionNotAcknowledgedException();
        }
    }

    // After the first attempt, the sender or the recipient gets some time to come back.
    public void requireAttemptOpen(Instant now) {
        if (nextAttemptAt != null && now.isBefore(nextAttemptAt)) {
            throw new NextAttemptTooEarlyException();
        }
    }

    public static void requireArrived(Instant arrivedAt) {
        if (arrivedAt == null) {
            throw new DriverNotArrivedException();
        }
    }

    // The elapsed time alone decides nothing: the driver must report the absence.
    public static void requireWaited(Instant arrivedAt, Instant now) {
        requireArrived(arrivedAt);
        if (now.isBefore(arrivedAt.plus(WAIT))) {
            throw new WaitNotOverException();
        }
    }

    public record Route(String reference, LocalDate date) {
    }

    public record Stop(Address address, TimeWindow timeWindow) {

        public Stop cityOnly() {
            return new Stop(new Address(null, address.city(), null, address.countryCode(),
                    null, null), timeWindow);
        }
    }

    public record Address(
            String street, String city, String postalCode, String countryCode,
            BigDecimal latitude, BigDecimal longitude
    ) {
    }

    public record TimeWindow(Instant startAt, Instant endAt) {
    }

    public record Parcel(String category, BigDecimal weightKg, boolean fragile) {
    }
}
