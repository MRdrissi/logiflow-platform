package com.logiflow.delivery.domain;

import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint.Contact;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint.TimeWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryPointTest {

    @Test
    void requiresContactAddressAndWindow() {
        assertThrows(IllegalArgumentException.class,
                () -> new DeliveryPoint(null, PICKUP.address(), PICKUP.timeWindow(), null));
        assertThrows(IllegalArgumentException.class,
                () -> new DeliveryPoint(PICKUP.contact(), null, PICKUP.timeWindow(), null));
        assertThrows(IllegalArgumentException.class,
                () -> new DeliveryPoint(PICKUP.contact(), PICKUP.address(), null, null));
    }

    @Test
    void requiresNonblankContactAndPreservesPhoneNumbers() {
        assertThrows(IllegalArgumentException.class, () -> new Contact(" ", "0600"));
        assertThrows(IllegalArgumentException.class, () -> new Contact("Amal", " "));
        assertEquals("+212600000001", PICKUP.contact().phoneNumber());
        assertEquals("0600000002", DESTINATION.contact().phoneNumber());
    }

    @Test
    void boundsOptionalInstructionsPerPoint() {
        assertNull(DESTINATION.instructions());
        assertDoesNotThrow(() -> new DeliveryPoint(PICKUP.contact(), PICKUP.address(),
                PICKUP.timeWindow(), "x".repeat(500)));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryPoint(
                PICKUP.contact(), PICKUP.address(), PICKUP.timeWindow(), "x".repeat(501)));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1800, 0, 1799, 1801})
    void requiresExactlyThirtyMinutes(int seconds) {
        Instant start = PICKUP.timeWindow().startAt();
        assertThrows(IllegalArgumentException.class, () -> new TimeWindow(start, start.plusSeconds(seconds)));
    }
}
