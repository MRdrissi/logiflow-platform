package com.logiflow.driver.domain.exception.update;

public class DriverVersionConflictException extends RuntimeException {

    public DriverVersionConflictException() {
        super("The driver has changed. Refresh the details.");
    }
}
