package com.logiflow.tracking.domain;

public class TrackingNotFoundException extends RuntimeException {

    public TrackingNotFoundException() {
        super("This tracking does not exist");
    }
}
