package com.logiflow.driver.domain.repository;

import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;

// A null status, availability or vehicle type does not filter.
public record DriverFilter(
        int page,
        int size,
        String search,
        AccountStatus accountStatus,
        Availability availability,
        VehicleType vehicleType
) {

    public DriverFilter {

        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid page or size");
        }

        search = search == null ? "" : search.strip();

        if (search.length() > 254) {
            throw new IllegalArgumentException("Search text is too long");
        }
    }

    public long offset() {
        return (long) page * size;
    }
}
