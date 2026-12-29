package com.logiflow.delivery.domain.exception.routing;

public class AddressNotResolvedException
        extends RuntimeException {

    public AddressNotResolvedException(String point) {
        super("Select the " + point + " location on the map, close to a road.");
    }
}
