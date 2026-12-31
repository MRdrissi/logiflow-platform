package com.logiflow.driver.domain.model.history;

// How an operation ended for this driver, whatever became of the delivery afterwards.
public enum HistoryOutcome {
    // The parcel was handed over, or every stop of the route is completed.
    COMPLETED,
    FAILED,
    // The parcel was given to another driver after a breakdown.
    TRANSFERRED,
    // Given to another driver, without any parcel to hand over.
    REASSIGNED,
    CANCELLED
}
