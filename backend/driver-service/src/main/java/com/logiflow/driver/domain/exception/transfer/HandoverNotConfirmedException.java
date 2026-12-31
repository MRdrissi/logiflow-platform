package com.logiflow.driver.domain.exception.transfer;

public class HandoverNotConfirmedException extends RuntimeException {

    public HandoverNotConfirmedException() {
        super("The other driver has not confirmed the handover yet.");
    }
}
