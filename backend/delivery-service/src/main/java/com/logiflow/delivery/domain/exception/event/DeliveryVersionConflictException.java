package com.logiflow.delivery.domain.exception.event;

public class DeliveryVersionConflictException
        extends RuntimeException {

    public DeliveryVersionConflictException(
            int expectedVersion,
            int actualVersion
    ) {
        super(
                "Expected delivery version " + expectedVersion
                        + " but actual version is " + actualVersion
        );
    }
}