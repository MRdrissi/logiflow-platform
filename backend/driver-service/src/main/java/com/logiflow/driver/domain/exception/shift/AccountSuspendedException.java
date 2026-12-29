package com.logiflow.driver.domain.exception.shift;

public class AccountSuspendedException extends RuntimeException {

    public AccountSuspendedException() {
        super("This account is suspended.");
    }
}
