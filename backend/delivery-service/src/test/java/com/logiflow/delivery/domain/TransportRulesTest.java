package com.logiflow.delivery.domain;

import com.logiflow.delivery.domain.exception.DeliveryNotFeasibleException;
import com.logiflow.delivery.domain.exception.InvalidTimeWindowException;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint.TimeWindow;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.RouteEstimate;
import com.logiflow.delivery.domain.service.TransportRules;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;

import static com.logiflow.delivery.DeliveryFixtures.DESTINATION;
import static com.logiflow.delivery.DeliveryFixtures.PARCEL;
import static com.logiflow.delivery.DeliveryFixtures.PICKUP;
import static org.junit.jupiter.api.Assertions.*;

class TransportRulesTest {

    private static final Instant PICKUP_START = PICKUP.timeWindow().startAt();

    @Test
    void buildsAThirtyMinuteWindowAroundTheSelectedTime() {
        TimeWindow window = TimeWindow.centeredOn(Instant.parse("2099-01-11T10:00:00Z"));

        assertEquals(Instant.parse("2099-01-11T09:45:00Z"), window.startAt());
        assertEquals(Instant.parse("2099-01-11T10:15:00Z"), window.endAt());
    }

    @Test
    void acceptsAPickupStartingNowAndRejectsThePast() {
        assertDoesNotThrow(() -> TransportRules.checkRequest(
                PICKUP, DESTINATION, PARCEL, PICKUP_START));

        assertThrows(InvalidTimeWindowException.class, () -> TransportRules.checkRequest(
                PICKUP, DESTINATION, PARCEL, PICKUP_START.plusMillis(1)));
    }

    @Test
    void rejectsADestinationClosingBeforeThePickupStarts() {
        assertThrows(DeliveryNotFeasibleException.class, () -> TransportRules.checkRequest(
                PICKUP, destinationClosingAt("2099-01-11T09:44:00Z"), PARCEL, PICKUP_START));
    }

    @Test
    void refusesAnUnsupportedCategoryOnNewOrdersOnly() {
        Parcel parcel = assertDoesNotThrow(() -> new Parcel("FURNITURE", "Chair", false,
                BigDecimal.ONE, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN));

        assertThrows(IllegalArgumentException.class, () -> TransportRules.checkRequest(
                PICKUP, DESTINATION, parcel, PICKUP_START));
    }

    // The pickup starts at 09:45 and the trip lasts 24 minutes.
    @Test
    void acceptsArrivalAtClosingTimeAndRejectsOneMinuteLess() {
        RouteEstimate trip = new RouteEstimate(
                PICKUP.address(), DESTINATION.address(), new BigDecimal("6.4"), 24);

        assertDoesNotThrow(() -> TransportRules.checkTrip(
                PICKUP, destinationClosingAt("2099-01-11T10:09:00Z"), trip));

        assertThrows(DeliveryNotFeasibleException.class, () -> TransportRules.checkTrip(
                PICKUP, destinationClosingAt("2099-01-11T10:08:00Z"), trip));
    }

    @ParameterizedTest
    @CsvSource({
            "500, 32, 24, 2",
            "1, 150, 160, 125",
            "1, 170, 10, 10",
            "1, 10, 170, 10",
            "1, 10, 10, 170"
    })
    void acceptsParcelsAtTheLimits(
            BigDecimal weight, BigDecimal length, BigDecimal width, BigDecimal height
    ) {
        assertDoesNotThrow(() -> TransportRules.checkRequest(
                PICKUP, DESTINATION, parcel(weight, length, width, height), PICKUP_START));
    }

    @ParameterizedTest
    @CsvSource({
            "500.001, 32, 24, 2, 500 kg",
            "1, 150, 160, 125.1, 3 cubic metres",
            "1, 170.1, 10, 10, 170 cm",
            "1, 10, 170.1, 10, 170 cm",
            "1, 10, 10, 170.1, 170 cm"
    })
    void rejectsParcelsBeyondTheLimits(
            BigDecimal weight, BigDecimal length, BigDecimal width, BigDecimal height,
            String limit
    ) {
        String message = assertThrows(DeliveryNotFeasibleException.class, () ->
                TransportRules.checkRequest(PICKUP, DESTINATION,
                        parcel(weight, length, width, height), PICKUP_START)).getMessage();

        assertTrue(message.contains(limit), message);
    }

    private static DeliveryPoint destinationClosingAt(String end) {
        Instant endAt = Instant.parse(end);

        return new DeliveryPoint(DESTINATION.contact(), DESTINATION.address(),
                new TimeWindow(endAt.minusSeconds(1800), endAt), null);
    }

    private static Parcel parcel(
            BigDecimal weight, BigDecimal length, BigDecimal width, BigDecimal height
    ) {
        return new Parcel("OTHER", "Parcel", false, weight, length, width, height);
    }
}
