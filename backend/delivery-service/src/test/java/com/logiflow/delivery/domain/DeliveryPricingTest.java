package com.logiflow.delivery.domain;

import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.service.DeliveryPricing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static com.logiflow.delivery.DeliveryFixtures.PARCEL;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryPricingTest {

    // Same cases as the tariff table of the contract.
    @ParameterizedTest
    @CsvSource({
            "6.4, 0.5, 32, 24, 2, false, 35",
            "6.5, 1, 20, 20, 10, false, 36",
            "14, 3, 30, 20, 15, false, 60",
            "14, 3, 30, 20, 15, true, 70",
            "10, 2, 50, 40, 30, false, 57"
    })
    void matchesTheReferencePrices(
            BigDecimal distance, BigDecimal weight,
            BigDecimal length, BigDecimal width, BigDecimal height,
            boolean fragile, BigDecimal price
    ) {
        Parcel parcel = new Parcel("OTHER", "Parcel", fragile, weight, length, width, height);

        assertEquals(Money.mad(price), DeliveryPricing.calculate(distance, parcel));
    }

    // 15 + 3 x 6.4 + weight gives 35.49, then 35.50.
    @ParameterizedTest
    @CsvSource({"1.29, 35", "1.3, 36"})
    void roundsTheFinalAmountHalfUp(BigDecimal weight, BigDecimal price) {
        assertEquals(Money.mad(price),
                DeliveryPricing.calculate(new BigDecimal("6.4"), parcel(weight, 10)));
    }

    // A side of 50 cm gives a volumetric weight of 25 kg.
    @ParameterizedTest
    @CsvSource({"24, 40", "25, 40", "26, 41"})
    void billsTheGreaterOfActualAndVolumetricWeight(BigDecimal weight, BigDecimal price) {
        assertEquals(Money.mad(price),
                DeliveryPricing.calculate(BigDecimal.ZERO, parcel(weight, 50)));
    }

    @Test
    void rejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryPricing.calculate(new BigDecimal("-0.1"), PARCEL));
        assertThrows(NullPointerException.class, () ->
                DeliveryPricing.calculate(null, PARCEL));
        assertThrows(NullPointerException.class, () ->
                DeliveryPricing.calculate(BigDecimal.ONE, null));
    }

    private static Parcel parcel(BigDecimal weight, int side) {
        BigDecimal length = BigDecimal.valueOf(side);

        return new Parcel("OTHER", "Parcel", false, weight, length, length, length);
    }
}
