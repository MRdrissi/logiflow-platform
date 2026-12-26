package com.logiflow.delivery.domain.exception.routing;

public class RoutingServiceUnavailableException
        extends RuntimeException {

    public RoutingServiceUnavailableException(String message) {
        super(message);
    }

    public RoutingServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
