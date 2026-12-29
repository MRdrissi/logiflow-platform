package com.logiflow.driver.domain.exception.route;

// Same answer for an unknown route and for the route of another driver.
public class RouteNotFoundException extends RuntimeException {

    public RouteNotFoundException() {
        super("Route not found.");
    }
}
