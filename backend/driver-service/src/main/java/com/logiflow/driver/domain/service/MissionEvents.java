package com.logiflow.driver.domain.service;

import com.logiflow.driver.domain.model.transfer.Receipt;

import java.time.Instant;
import java.util.UUID;

// Must be called in the transaction that saves the mission.
public interface MissionEvents {

    void acknowledged(UUID missionId, UUID deliveryId, UUID driverId, Instant acknowledgedAt);

    // The route identifies the assignment the driver leaves for.
    void pickupRequested(UUID missionId, UUID deliveryId, UUID driverId, UUID routeId,
                         Instant requestedAt);

    void dropOffRequested(UUID missionId, UUID deliveryId, UUID driverId, UUID routeId,
                          Instant requestedAt);

    void transferConfirmed(UUID deliveryId, Receipt receipt, Instant receivedAt);

    // No other attempt is possible: the delivery service closes the delivery or asks for
    // the return of the parcel.
    void attemptsExhausted(UUID missionId, UUID deliveryId, UUID driverId, UUID routeId,
                           Instant occurredAt);

    void returnRequested(UUID missionId, UUID deliveryId, UUID driverId, UUID routeId,
                         Instant requestedAt);
}
