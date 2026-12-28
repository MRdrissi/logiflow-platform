package com.logiflow.delivery.domain.service;

import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

// Tariff of the contract, in MAD. TransportRules checks the parcel limits beforehand.
public final class DeliveryPricing {

    private static final BigDecimal BASE_FEE = BigDecimal.valueOf(15);
    private static final BigDecimal RATE_PER_KM = BigDecimal.valueOf(3);
    private static final BigDecimal RATE_PER_KG = BigDecimal.ONE;
    private static final BigDecimal FRAGILE_SURCHARGE = BigDecimal.TEN;

    // Volumetric weight: 5000 cubic centimetres count as 1 kg.
    private static final BigDecimal KG_PER_CM3 = new BigDecimal("0.0002");

    private DeliveryPricing() {
    }

    // The distance is the rounded value returned to the client.
    public static Money calculate(BigDecimal distanceKm, Parcel parcel) {

        Objects.requireNonNull(distanceKm, "distanceKm");
        Objects.requireNonNull(parcel, "parcel");

        if (distanceKm.signum() < 0) {
            throw new IllegalArgumentException("Distance must be nonnegative");
        }

        BigDecimal amount = BASE_FEE
                .add(RATE_PER_KM.multiply(distanceKm))
                .add(RATE_PER_KG.multiply(billableWeight(parcel)));

        if (parcel.fragile()) {
            amount = amount.add(FRAGILE_SURCHARGE);
        }

        // Only the final amount is rounded, to the whole dirham.
        return Money.mad(amount.setScale(0, RoundingMode.HALF_UP));
    }

    private static BigDecimal billableWeight(Parcel parcel) {
        BigDecimal volumetricWeight = parcel.lengthCm()
                .multiply(parcel.widthCm())
                .multiply(parcel.heightCm())
                .multiply(KG_PER_CM3);

        return parcel.weightKg().max(volumetricWeight);
    }
}
