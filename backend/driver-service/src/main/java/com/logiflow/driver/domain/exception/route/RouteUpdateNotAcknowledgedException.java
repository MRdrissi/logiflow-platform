package com.logiflow.driver.domain.exception.route;

public class RouteUpdateNotAcknowledgedException extends RuntimeException {

    public RouteUpdateNotAcknowledgedException() {
        super("The updated route must be acknowledged first.");
    }
}
