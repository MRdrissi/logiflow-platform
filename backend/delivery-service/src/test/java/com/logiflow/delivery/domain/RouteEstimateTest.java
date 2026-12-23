package com.logiflow.delivery.domain;

import com.logiflow.delivery.DeliveryFixtures;
import com.logiflow.delivery.domain.model.valueobjects.Address;
import com.logiflow.delivery.domain.model.valueobjects.RouteEstimate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class RouteEstimateTest {

    private static final Address PICKUP = DeliveryFixtures.PICKUP.address();
    private static final Address DESTINATION = DeliveryFixtures.DESTINATION.address();

    @ParameterizedTest
    @CsvSource({
            "6400, 1440, 6.4, 24",
            "6449.9, 1440.1, 6.4, 25",
            "6450, 1499, 6.5, 25",
            "0, 0, 0.0, 0"
    })
    void roundsDistanceHalfUpAndDurationToTheNextMinute(
            BigDecimal meters, BigDecimal seconds, BigDecimal distanceKm, int minutes
    ) {
        RouteEstimate estimate =
                RouteEstimate.of(PICKUP, DESTINATION, meters, seconds);

        assertEquals(distanceKm, estimate.distanceKm());
        assertEquals(minutes, estimate.durationMinutes());
    }

    @Test
    void rejectsUnresolvedAddressesAndNegativeValues() {
        Address unresolved = new Address("Street", "Rabat", null, "MA", null, null);

        assertThrows(IllegalArgumentException.class, () ->
                new RouteEstimate(unresolved, DESTINATION, BigDecimal.ONE, 1));
        assertThrows(IllegalArgumentException.class, () ->
                new RouteEstimate(PICKUP, DESTINATION, new BigDecimal("-0.1"), 1));
        assertThrows(IllegalArgumentException.class, () ->
                new RouteEstimate(PICKUP, DESTINATION, BigDecimal.ONE, -1));
    }
}
