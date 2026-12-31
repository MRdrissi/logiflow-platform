package com.logiflow.driver.domain.model.route;

public enum StopType {
    PICKUP,
    DROP_OFF,
    // An undelivered parcel goes back to its sender. This stop replaces the drop-off.
    RETURN
}
