package com.logiflow.driver.domain.model.mission;

// Not the delivery status: a delivery stays SCHEDULED when its mission is acknowledged.
public enum MissionStatus {
    // Given to the driver, not acknowledged yet.
    ASSIGNED,
    // The driver has read it: required before the pickup.
    ACKNOWLEDGED,
    // The parcel is with another driver, whose vehicle broke down. The driver will receive
    // it at the pickup of this mission.
    INCOMING,
    // The parcel was handed over to the recipient.
    COMPLETED,
    // Closed by the system: the pickup failed, or the parcel was returned to its sender.
    FAILED,
    // Cancelled by the client before the pickup.
    CANCELLED,
    // Given to another driver.
    REASSIGNED
}
