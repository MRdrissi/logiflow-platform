package com.logiflow.driver.domain.exception.delivery;

// The parcel was received, but the delivery has not resumed yet.
public class DeliveryInterruptedException extends RuntimeException {

    public DeliveryInterruptedException() {
        super("The delivery is still interrupted.");
    }
}
