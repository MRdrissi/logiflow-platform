package com.logiflow.driver.domain.exception.account;

public class EmailAlreadyUsedException extends RuntimeException {

    public EmailAlreadyUsedException() {
        super("This email is already used.");
    }
}
