package com.logiflow.driver.domain.exception.mission;

public class DriverNotArrivedException extends RuntimeException {

    public DriverNotArrivedException() {
        super("An absence can only be reported after the arrival.");
    }
}
