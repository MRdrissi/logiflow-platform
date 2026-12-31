package com.logiflow.driver.domain.exception.transfer;

// Same answer for an unknown delivery, another driver and the wrong role.
public class TransferNotFoundException extends RuntimeException {

    public TransferNotFoundException() {
        super("Transfer not found.");
    }
}
