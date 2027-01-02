package com.logiflow.tracking.domain.model;

import java.util.UUID;

// What the client and the administrator see of one delivery: the last position only, because
// the earlier ones may reveal the addresses of other clients.
public record DeliveryTracking(UUID deliveryId, Status status, Position position) {

    public enum Status {
        // Before the departure to the pickup, or while another driver is expected to leave.
        WAITING,
        ACTIVE,
        // The position stays at the place of the breakdown.
        INTERRUPTED,
        ENDED
    }
}
