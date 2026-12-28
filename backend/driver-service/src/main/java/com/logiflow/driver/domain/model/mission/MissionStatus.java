package com.logiflow.driver.domain.model.mission;

public enum MissionStatus {
    SCHEDULED,
    // Cancelled by the client before the pickup.
    CANCELLED,
    // Given to another driver.
    REASSIGNED
}
