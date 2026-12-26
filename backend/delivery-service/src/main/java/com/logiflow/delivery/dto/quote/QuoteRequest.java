package com.logiflow.delivery.dto.quote;

import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.Address;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;

import java.math.BigDecimal;
import java.time.Instant;

// Missing fields stay null here: the domain objects validate them.
public record QuoteRequest(
        PointRequest pickup,
        PointRequest destination,
        ParcelRequest parcel
) {

    public record PointRequest(
            ContactRequest contact,
            AddressRequest address,
            TimeWindowRequest timeWindow,
            String instructions
    ) {
        public DeliveryPoint toDomain() {
            return new DeliveryPoint(
                    contact == null ? null
                            : new DeliveryPoint.Contact(contact.fullName(), contact.phoneNumber()),
                    address == null ? null
                            : new Address(address.street(), address.city(), address.postalCode(),
                            address.countryCode(), address.latitude(), address.longitude()),
                    timeWindow == null ? null
                            : new DeliveryPoint.TimeWindow(timeWindow.startAt(), timeWindow.endAt()),
                    instructions);
        }
    }

    public record ContactRequest(String fullName, String phoneNumber) {
    }

    public record AddressRequest(
            String street, String city, String postalCode, String countryCode,
            BigDecimal latitude, BigDecimal longitude
    ) {
    }

    public record TimeWindowRequest(Instant startAt, Instant endAt) {
    }

    public record ParcelRequest(
            String category, String description, Boolean fragile, BigDecimal weightKg,
            BigDecimal lengthCm, BigDecimal widthCm, BigDecimal heightCm
    ) {
        public Parcel toDomain() {
            return new Parcel(category, description, fragile, weightKg,
                    lengthCm, widthCm, heightCm);
        }
    }
}
