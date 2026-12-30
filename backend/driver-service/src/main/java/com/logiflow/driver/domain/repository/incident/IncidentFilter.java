package com.logiflow.driver.domain.repository.incident;

import java.util.UUID;

// A null driver or delivery does not filter.
public record IncidentFilter(int page, int size, UUID driverId, UUID deliveryId) {

    public IncidentFilter {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid page or size");
        }
    }

    public long offset() {
        return (long) page * size;
    }
}
