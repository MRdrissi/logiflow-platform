package com.logiflow.driver.domain.exception.mission;

public class NextAttemptTooEarlyException extends RuntimeException {

    public NextAttemptTooEarlyException() {
        super("The next attempt is planned later.");
    }
}
