package com.logiflow.delivery.domain.service;

import com.logiflow.delivery.domain.exception.routing.DeliveryNotFeasibleException;
import com.logiflow.delivery.domain.exception.validation.InvalidTimeWindowException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.ParcelCategory;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;
import com.logiflow.delivery.domain.model.valueobjects.location.RouteEstimate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

// Current rules for quotes and new deliveries. Replayed events are never checked against them.
public final class TransportRules {

    private static final BigDecimal MAX_WEIGHT_KG = BigDecimal.valueOf(500);
    private static final BigDecimal MAX_SIDE_CM = BigDecimal.valueOf(170);
    private static final BigDecimal MAX_VOLUME_CM3 = BigDecimal.valueOf(3_000_000);

    private TransportRules() {
    }

    // Checks that need no route, so an impossible request never reaches the provider.
    public static void checkRequest(
            DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel, Instant now
    ) {
        Objects.requireNonNull(pickup, "pickup");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(parcel, "parcel");
        Objects.requireNonNull(now, "now");

        if (pickup.timeWindow().startAt().isBefore(now)) {
            throw new InvalidTimeWindowException("The pickup cannot start in the past.");
        }

        // Even an instant trip must arrive before the destination window closes.
        checkTravelTime(pickup, destination, Duration.ZERO);
        checkParcel(parcel);
    }

    // A feasible trip does not mean that a courier is available.
    public static void checkTrip(
            DeliveryPoint pickup, DeliveryPoint destination, RouteEstimate estimate
    ) {
        Objects.requireNonNull(estimate, "estimate");

        checkTravelTime(pickup, destination, Duration.ofMinutes(estimate.durationMinutes()));
    }

    private static void checkTravelTime(
            DeliveryPoint pickup, DeliveryPoint destination, Duration travelTime
    ) {
        if (!Delivery.canArriveInTime(pickup, destination, travelTime)) {
            throw new DeliveryNotFeasibleException(
                    "The route cannot fit the selected time windows.");
        }
    }

    private static void checkParcel(Parcel parcel) {

        if (!ParcelCategory.isSupported(parcel.category())) {
            throw new IllegalArgumentException("Unsupported parcel category");
        }

        if (parcel.weightKg().compareTo(MAX_WEIGHT_KG) > 0) {
            throw new DeliveryNotFeasibleException("The parcel must not exceed 500 kg.");
        }

        BigDecimal longestSide = parcel.lengthCm().max(parcel.widthCm()).max(parcel.heightCm());

        if (longestSide.compareTo(MAX_SIDE_CM) > 0) {
            throw new DeliveryNotFeasibleException(
                    "The longest side of the parcel must not exceed 170 cm.");
        }

        BigDecimal volume = parcel.lengthCm()
                .multiply(parcel.widthCm()).multiply(parcel.heightCm());

        if (volume.compareTo(MAX_VOLUME_CM3) > 0) {
            throw new DeliveryNotFeasibleException(
                    "The parcel volume must not exceed 3 cubic metres.");
        }
    }
}
