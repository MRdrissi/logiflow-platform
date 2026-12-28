package com.logiflow.driver.domain.repository.mission;

import com.logiflow.driver.domain.model.mission.Mission;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// Only the latest assignment of a delivery to the driver is returned.
public interface MissionStore {

    // Scheduled missions, and removed ones until the end of their route date.
    // Ordered by the start of the pickup window, then by reference.
    List<Mission> findCurrent(UUID driverId, LocalDate today);

    Optional<Mission> find(UUID driverId, UUID deliveryId);
}
