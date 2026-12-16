package com.logiflow.delivery.domain.model;

import java.time.Duration;
import java.time.Instant;

public record DeliveryPoint(
        Contact contact,
        Address address,
        TimeWindow timeWindow,
        String instructions
) {

    public DeliveryPoint {
        if (contact == null) {
            throw new IllegalArgumentException("Contact is required");
        }

        if (address == null) {
            throw new IllegalArgumentException("Address is required");
        }

        if (timeWindow == null) {
            throw new IllegalArgumentException("Time window is required");
        }

        if (instructions != null && instructions.length() > 500) {
            throw new IllegalArgumentException("Instructions must not exceed 500 characters");
        }
    }

    public record Contact(String fullName, String phoneNumber) {
        public Contact {
            if (fullName == null || fullName.isBlank()) {
                throw new IllegalArgumentException("Contact full name is required");
            }

            if (phoneNumber == null || phoneNumber.isBlank()) {
                throw new IllegalArgumentException("Contact phone number is required");
            }
        }
    }

    public record TimeWindow(Instant startAt, Instant endAt) {
        public TimeWindow {
            if (startAt == null || endAt == null
                    || !Duration.between(startAt, endAt).equals(Duration.ofMinutes(30))) {
                throw new IllegalArgumentException("A time window must span exactly 30 minutes");
            }
        }
    }
}
