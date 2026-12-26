package com.logiflow.delivery.domain.service;

import com.logiflow.delivery.domain.model.valueobjects.location.Address;
import com.logiflow.delivery.domain.model.valueobjects.location.RouteEstimate;

public interface RouteEstimator {

    // Both addresses must carry the coordinates selected by the client on the map.
    RouteEstimate estimate(Address pickup, Address destination);
}
