package com.logiflow.driver.domain.exception.update;

public class DriverBusyException extends RuntimeException {

    public DriverBusyException() {
        super("This operation is not possible during a route.");
    }
}
