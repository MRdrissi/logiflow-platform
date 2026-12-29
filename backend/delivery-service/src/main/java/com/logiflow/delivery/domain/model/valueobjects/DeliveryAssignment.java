package com.logiflow.delivery.domain.model.valueobjects;

import java.util.Objects;
import java.util.UUID;

// Stable internal identifiers only. Contact details and public route references can change.
public record DeliveryAssignment(UUID driverId, UUID routeId) {

    public DeliveryAssignment {
        Objects.requireNonNull(driverId, "driverId");
        Objects.requireNonNull(routeId, "routeId");
    }
}
