package com.logiflow.driver.domain.model.incident;

public enum IncidentStepType {
    REPORTED,
    // Not collected yet: another driver has the delivery and both routes are updated.
    REASSIGNED,
    // Collected: the driver keeps the parcel until another driver receives it.
    TRANSFER_OPENED,
    // Another driver will receive the parcel. The meeting is in the route of this driver.
    TRANSFER_ASSIGNED,
    // The driver who holds the parcel gave it, but stays in charge until the receipt.
    HANDOVER_CONFIRMED,
    // The other driver has the parcel: both loads are updated.
    RECEIPT_CONFIRMED,
    // Absence: another attempt is planned later in the same route.
    ATTEMPT_RESCHEDULED,
    // Absence: no other attempt is possible. The driver keeps any collected parcel.
    ATTEMPTS_EXHAUSTED,
    // The parcel on board goes back to its sender: the return is in the route.
    RETURN_PLANNED,
    // The system closed the delivery as FAILED. No parcel is on board any more.
    DELIVERY_FAILED
}
