package com.logiflow.delivery.domain;

import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static com.logiflow.delivery.DeliveryFixtures.parcel;
import static java.math.BigDecimal.ONE;
import static org.junit.jupiter.api.Assertions.*;

class ParcelTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-1"})
    void requiresPositiveMeasurements(BigDecimal value) {
        assertAll(
                () -> invalid(value, ONE, ONE, ONE),
                () -> invalid(ONE, value, ONE, ONE),
                () -> invalid(ONE, ONE, value, ONE),
                () -> invalid(ONE, ONE, ONE, value)
        );
    }

    private void invalid(BigDecimal weight, BigDecimal length, BigDecimal width, BigDecimal height) {
        assertThrows(IllegalArgumentException.class,
                () -> new Parcel("DOCUMENTS", "Docs", false, weight, length, width, height));
    }

    @Test
    void requiresCategoryDescriptionAndExplicitFragility() {
        assertAll(
                () -> invalidDetails(" ", "Docs", false),
                () -> invalidDetails("DOCUMENTS", " ", true),
                () -> invalidDetails("DOCUMENTS", "x".repeat(256), false),
                () -> invalidDetails("DOCUMENTS", "Docs", null)
        );
        assertFalse(parcel("0.001").fragile());
    }

    private void invalidDetails(String category, String description, Boolean fragile) {
        assertThrows(IllegalArgumentException.class,
                () -> new Parcel(category, description, fragile, ONE, ONE, ONE, ONE));
    }

    @Test
    void enforcesWeightPrecisionAndNormalizesEquivalentValues() {
        assertThrows(IllegalArgumentException.class, () -> parcel("0.1234"));
        assertEquals(parcel("0.500"), parcel("0.5"));
    }
}
