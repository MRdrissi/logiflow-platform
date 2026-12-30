package com.logiflow.driver.domain.model.mission;

// Not the delivery status: a delivery stays SCHEDULED when its mission is acknowledged.
public enum MissionStatus {
    // Given to the driver, not acknowledged yet.
    ASSIGNED,
    // The driver has read it: required before the pickup.
    ACKNOWLEDGED,
    // The parcel was handed over to the recipient.
    COMPLETED,
    // Cancelled by the client before the pickup.
    CANCELLED,
    // Given to another driver.
    REASSIGNED
}
