package com.logiflow.driver.domain.exception.account;

public class AccountAlreadyActivatedException extends RuntimeException {

    public AccountAlreadyActivatedException() {
        super("The driver has already used this account.");
    }
}
