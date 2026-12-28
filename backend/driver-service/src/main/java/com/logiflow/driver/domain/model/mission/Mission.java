package com.logiflow.driver.domain.model.mission;

import java.math.BigDecimal;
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
        Instant removedAt
) {

    public record Route(String reference, LocalDate date) {
    }

    public record Stop(Address address, TimeWindow timeWindow) {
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
