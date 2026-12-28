package com.logiflow.driver.domain.service;

import java.time.Instant;
import java.util.UUID;

// Must be called in the transaction that saves the mission.
public interface MissionEvents {

    void acknowledged(UUID missionId, UUID deliveryId, UUID driverId, Instant acknowledgedAt);
}
