package com.logiflow.delivery.domain.repository;

import com.logiflow.delivery.domain.model.valueobjects.Address;
import com.logiflow.delivery.domain.model.valueobjects.RouteEstimate;

public interface RouteEstimator {

    // Both addresses must carry the coordinates selected by the client on the map.
    RouteEstimate estimate(Address pickup, Address destination);
}
