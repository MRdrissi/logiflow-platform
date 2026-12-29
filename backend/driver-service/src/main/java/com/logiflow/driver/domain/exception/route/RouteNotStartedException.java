package com.logiflow.driver.domain.exception.route;

public class RouteNotStartedException extends RuntimeException {

    public RouteNotStartedException() {
        super("This route is planned for a later day.");
    }
}
