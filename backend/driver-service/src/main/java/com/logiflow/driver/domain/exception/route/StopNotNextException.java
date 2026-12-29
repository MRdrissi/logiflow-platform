package com.logiflow.driver.domain.exception.route;

public class StopNotNextException extends RuntimeException {

    public StopNotNextException() {
        super("This stop is not the next one of the route.");
    }
}
