package com.logiflow.driver.domain.exception.mission;

public class WaitNotOverException extends RuntimeException {

    public WaitNotOverException() {
        super("An absence can only be reported ten minutes after the arrival.");
    }
}
