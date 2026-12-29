package com.logiflow.delivery.domain.model.valueobjects;

import com.logiflow.delivery.domain.exception.validation.InvalidParcelDimensionsException;

import java.math.BigDecimal;

public record Parcel(
        String category,
        String description,
        Boolean fragile,
        BigDecimal weightKg,
        BigDecimal lengthCm,
        BigDecimal widthCm,
        BigDecimal heightCm
) {

    public Parcel {

        if (category == null || category.isBlank()) {
            throw new IllegalArgumentException("Category is required");
        }

        if (description == null || description.isBlank()
                || description.length() > 255) {
            throw new IllegalArgumentException(
                    "Invalid parcel description"
            );
        }

        if (fragile == null) {
            throw new IllegalArgumentException("Fragility is required");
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

        weightKg = weightKg.stripTrailingZeros();

        lengthCm = positive(lengthCm, "length");
        widthCm = positive(widthCm, "width");
        heightCm = positive(heightCm, "height");
    }

    private static BigDecimal positive(BigDecimal value, String dimension) {
        if (value == null || value.signum() <= 0) {
            throw new InvalidParcelDimensionsException("Invalid parcel " + dimension);
        }
        return value.stripTrailingZeros();
    }
}
