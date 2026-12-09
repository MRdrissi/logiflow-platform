package com.logiflow.delivery.domain.model;

import java.util.Locale;
import java.util.Set;

public record Address(
        String street,
        String city,
        String postalCode,
        String countryCode
) {

    private static final Set<String> COUNTRY_CODES =
            Set.of(Locale.getISOCountries());

    public Address {

        if (street == null || street.isBlank()
                || street.length() > 255) {
            throw new IllegalArgumentException(
                    "Invalid street"
            );
        }

        if (city == null || city.isBlank()
                || city.length() > 100) {
            throw new IllegalArgumentException(
                    "Invalid city"
            );
        }

        if (postalCode != null && postalCode.length() > 20) {
            throw new IllegalArgumentException(
                    "Invalid postal code"
            );
        }

        if (countryCode == null
                || !COUNTRY_CODES.contains(countryCode)) {
            throw new IllegalArgumentException(
                    "Invalid country code"
            );
        }
    }
}