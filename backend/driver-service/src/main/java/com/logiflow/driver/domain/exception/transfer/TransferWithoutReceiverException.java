package com.logiflow.driver.domain.exception.transfer;

public class TransferWithoutReceiverException extends RuntimeException {

    public TransferWithoutReceiverException() {
        super("No driver can receive this parcel yet.");
    }
}
