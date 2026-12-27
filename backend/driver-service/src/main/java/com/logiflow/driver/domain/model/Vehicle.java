package com.logiflow.driver.domain.model;

import com.logiflow.driver.domain.model.enums.VehicleType;

import java.math.BigDecimal;
import java.util.Locale;

public record Vehicle(
        VehicleType type,
        String brand,
        String model,
        String registrationNumber
) {

    // Every vehicle has the same capacity: contract, section 3.
    public static final BigDecimal MAX_WEIGHT_KG = BigDecimal.valueOf(500);
    public static final BigDecimal MAX_VOLUME_M3 = BigDecimal.valueOf(3);

    public Vehicle {

        if (type == null) {
            throw new IllegalArgumentException("Invalid vehicle type");
        }

        brand = Driver.requireText(brand, 50, "Invalid vehicle brand");
        model = Driver.requireText(model, 50, "Invalid vehicle model");
        registrationNumber = Driver.requireText(
                registrationNumber, 20, "Invalid registration number")
                .toUpperCase(Locale.ROOT);
    }
}
