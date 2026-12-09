package com.logiflow.delivery.domain.model;

import java.math.BigDecimal;

public record Parcel(
        String description,
        BigDecimal weightKg
) {

    public Parcel {

        if (description == null || description.isBlank()
                || description.length() > 255) {
            throw new IllegalArgumentException(
                    "Invalid parcel description"
            );
        }

        if (weightKg == null || weightKg.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Parcel weight must be strictly positive"
            );
        }

        if (weightKg.scale() > 3) {
            throw new IllegalArgumentException(
                    "Parcel weight must have at most 3 decimal places"
            );
        }
    }
}