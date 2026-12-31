package com.logiflow.driver.domain.model.incident;

public enum IncidentStepType {
    REPORTED,
    // Not collected yet: another driver has the delivery and both routes are updated.
    REASSIGNED,
    // Collected: the driver keeps the parcel until another driver receives it.
    TRANSFER_OPENED,
    // Another driver will receive the parcel. The meeting is in the route of this driver.
    TRANSFER_ASSIGNED,
    // Absence: another attempt is planned later in the same route.
    ATTEMPT_RESCHEDULED,
    // Absence: no other attempt is possible. The driver keeps any collected parcel.
    ATTEMPTS_EXHAUSTED
}
