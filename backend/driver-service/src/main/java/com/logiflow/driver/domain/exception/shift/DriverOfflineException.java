package com.logiflow.driver.domain.exception.shift;

public class DriverOfflineException extends RuntimeException {

    public DriverOfflineException() {
        super("This driver is not on shift.");
    }
}
