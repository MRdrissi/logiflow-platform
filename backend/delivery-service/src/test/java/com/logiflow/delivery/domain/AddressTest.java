package com.logiflow.delivery.domain;

import com.logiflow.delivery.domain.model.valueobjects.Address;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class AddressTest {

    @Test
    void acceptsPostalInputWithoutCoordinates() {
        var address = new Address("a".repeat(255), "b".repeat(100), "0".repeat(20),
                "MA", null, null);
        assertFalse(address.hasCoordinates());
    }

    @Test
    void rejectsInvalidPostalFields() {
        assertAll(
                () -> invalid(" ", "Rabat", null, "MA"),
                () -> invalid("Street", "", null, "MA"),
                () -> invalid("Street", "Rabat", null, "ZZ"),
                () -> invalid("a".repeat(256), "Rabat", null, "MA"),
                () -> invalid("Street", "a".repeat(101), null, "MA"),
                () -> invalid("Street", "Rabat", "a".repeat(21), "MA")
        );
    }

    private void invalid(String street, String city, String code, String country) {
        assertThrows(IllegalArgumentException.class,
                () -> new Address(street, city, code, country, null, null));
    }

    @ParameterizedTest
    @CsvSource({"90,180", "-90,-180", "0,0"})
    void acceptsCoordinateBoundaries(BigDecimal latitude, BigDecimal longitude) {
        assertTrue(new Address("Street", "Rabat", null, "MA", latitude, longitude)
                .hasCoordinates());
    }

    @ParameterizedTest
    @CsvSource({"90.01,0", "-90.01,0", "0,180.01", "0,-180.01", ",0", "0,"})
    void rejectsInvalidCoordinates(BigDecimal latitude, BigDecimal longitude) {
        assertThrows(IllegalArgumentException.class,
                () -> new Address("Street", "Rabat", null, "MA", latitude, longitude));
    }
}
