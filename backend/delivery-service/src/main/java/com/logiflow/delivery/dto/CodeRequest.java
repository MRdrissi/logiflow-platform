package com.logiflow.delivery.dto;

// Six digits given to the driver by the sender or the recipient.
public record CodeRequest(String code) {

    // The value must never reach a log.
    @Override
    public String toString() {
        return "CodeRequest";
    }
}
