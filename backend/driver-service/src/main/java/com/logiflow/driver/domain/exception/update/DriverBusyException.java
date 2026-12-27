package com.logiflow.driver.domain.exception.update;

public class DriverBusyException extends RuntimeException {

    public DriverBusyException() {
        super("This driver is on a route and cannot be edited.");
    }
}
