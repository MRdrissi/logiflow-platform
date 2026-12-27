package com.logiflow.driver.domain.exception.driver;

public class DriverNotFoundException extends RuntimeException {

    public DriverNotFoundException() {
        super("Driver not found.");
    }
}
