package com.logiflow.driver.domain.exception.incident;

public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException() {
        super("This key was already used for another report.");
    }
}
