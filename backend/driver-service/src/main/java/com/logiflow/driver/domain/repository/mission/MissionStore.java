package com.logiflow.driver.domain.repository.mission;

import com.logiflow.driver.domain.model.mission.Mission;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// Only the latest assignment of a delivery to the driver is returned.
public interface MissionStore {

    // Assigned and acknowledged missions, and removed ones until the end of their route date.
    // Ordered by the start of the pickup window, then by reference.
    List<Mission> findCurrent(UUID driverId, LocalDate today);

    Optional<Mission> find(UUID driverId, UUID deliveryId);

    // Returns the mission ID, or nothing when no mission is waiting for it.
    // A simultaneous acknowledgement or removal is awaited: the first change wins.
    Optional<UUID> acknowledge(UUID driverId, UUID deliveryId, Instant acknowledgedAt);

    // Records that the driver has read the update of the route. The mission stays INCOMING
    // until the receipt. Changes nothing for another status or a repeated command.
    void acknowledgeTransfer(UUID driverId, UUID deliveryId, Instant acknowledgedAt);

    record Departure(UUID missionId, UUID routeId) {
    }

    // The caller holds the lock of the driver and has checked the mission.
    Departure requestPickup(UUID driverId, UUID deliveryId, Instant requestedAt);

    Departure requestDropOff(UUID driverId, UUID deliveryId, Instant requestedAt);

    Departure requestReturn(UUID driverId, UUID deliveryId, Instant requestedAt);
}
