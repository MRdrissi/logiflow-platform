package com.logiflow.driver.domain.exception.shift;

public class ParcelsAwaitingTransferException extends RuntimeException {

    public ParcelsAwaitingTransferException() {
        super("Parcels of a broken down vehicle are still waiting for another driver.");
    }
}
