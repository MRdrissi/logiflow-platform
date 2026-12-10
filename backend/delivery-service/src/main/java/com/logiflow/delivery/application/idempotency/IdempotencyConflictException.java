package com.logiflow.delivery.application.idempotency;

public class IdempotencyConflictException
        extends RuntimeException {

    public IdempotencyConflictException() {
        super(
                "Command ID was already used "
                        + "with a different request"
        );
    }
}