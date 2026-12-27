package com.logiflow.driver.domain.exception.driver;

public class RegistrationNumberAlreadyUsedException extends RuntimeException {

    public RegistrationNumberAlreadyUsedException() {
        super("This registration number is already used.");
    }
}
