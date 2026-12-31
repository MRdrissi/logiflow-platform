package com.logiflow.driver.domain.model.assignment;

import java.time.Instant;
import java.util.UUID;

// Alert for the administration: a parcel that its sender did not take back. The fields are
// the body of the contract, section 6.24.
public record DelayedReturn(
        UUID deliveryId, String reference, String city, Holder driver,
        Instant requiredAt, int failedAttempts,
        // Null when no return was tried yet.
        Instant nextAttemptAt
) {

    // The driver who has the parcel on board.
    public record Holder(UUID driverId, String firstName, String lastName) {}
}
